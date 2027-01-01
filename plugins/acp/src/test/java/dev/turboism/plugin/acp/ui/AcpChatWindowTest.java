package dev.turboism.plugin.acp.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.protocol.AcpListener;
import dev.turboism.plugin.acp.protocol.AcpPermissionFormatter;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpSessionSummary;
import dev.turboism.plugin.acp.support.NativeCustomModelDiscovery;
import dev.turboism.plugin.acp.ui.composer.AcpQuickCommands;
import dev.turboism.plugin.acp.ui.composer.AcpSlashCommands;
import dev.turboism.plugin.acp.ui.composer.AcpStatusDotLabel;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.session.AcpAnimatedSessionList;
import dev.turboism.plugin.acp.ui.session.AcpSessionItem;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.acp.ui.theme.AcpTurnMeter;
import dev.turboism.plugin.acp.ui.transcript.AcpTranscriptImages;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.Dimension;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.text.AttributedString;
import java.text.MessageFormat;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.Action;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.text.DefaultEditorKit;
import org.junit.jupiter.api.Test;

final class AcpChatWindowTest {

    @Test
    void sessionDatesUseLocalDateAndTimeAndHandleMissingMetadata() {
        assertEquals(
                "2026-08-25 18:00",
                AcpChatWindow.sessionDateTime("2026-08-25T10:00:00Z", java.time.ZoneId.of("Asia/Shanghai")));
        assertEquals("", AcpChatWindow.sessionDateTime("active", java.time.ZoneId.of("UTC")));
        assertEquals("", AcpChatWindow.sessionDateTime("", java.time.ZoneId.of("UTC")));
        assertEquals("invalid", AcpChatWindow.sessionDateTime("invalid", java.time.ZoneId.of("UTC")));
    }

    @Test
    void modelChoicesIncludePersistedCustomModelsWithoutDuplicates() {
        final AcpConfigOption model = new AcpConfigOption(
                "model",
                "Model",
                "current-custom",
                java.util.List.of(new AcpConfigOption.Choice("model-a", "Model A")));
        assertEquals(
                java.util.List.of("model-a", "provider/custom", "current-custom"),
                AcpComposerOptionsPresenter.modelChoices(
                                model, java.util.List.of("provider/custom", "model-a", "bad model"))
                        .stream()
                        .map(AcpConfigOption.Choice::value)
                        .toList());
    }

    @Test
    void modelChoicesMergeDeepSeekDiscoveryAndEncodeOpaqueProtocolValues() {
        final String current = "[\"deepseek-official\",\"deepseek-v4-flash\"]";
        final AcpConfigOption grouped = new AcpConfigOption(
                "model",
                "Model",
                "model",
                "",
                current,
                java.util.List.of(new AcpConfigOption.Choice(current, "DeepSeek Flash")));
        final NativeCustomModelDiscovery.DiscoveredModel discovered = new NativeCustomModelDiscovery.DiscoveredModel(
                "my-gateway/custom-a", "Custom A", "My Gateway/custom-a");
        final var encoded = AcpComposerOptionsPresenter.modelChoices(
                grouped, java.util.List.of("manual-provider/manual-model"), java.util.List.of(discovered));
        assertEquals(
                java.util.List.of(current, "[\"my-gateway\",\"custom-a\"]", "[\"manual-provider\",\"manual-model\"]"),
                encoded.stream().map(AcpConfigOption.Choice::value).toList());
        assertEquals("Custom A", encoded.get(1).name());
        assertEquals("My Gateway/custom-a", encoded.get(1).description());

        final AcpConfigOption legacy = new AcpConfigOption(
                "model", "Model", "existing", java.util.List.of(new AcpConfigOption.Choice("existing", "Existing")));
        assertEquals(
                java.util.List.of("existing", "my-gateway/custom-a", "manual-provider/manual-model"),
                AcpComposerOptionsPresenter.modelChoices(
                                legacy,
                                java.util.List.of("manual-provider/manual-model"),
                                java.util.List.of(discovered))
                        .stream()
                        .map(AcpConfigOption.Choice::value)
                        .toList());
    }

    @Test
    void sessionRendererShowsTitleProjectAndTrailingTimeWithoutHtml() {
        final AcpChatWindow.SessionRenderer renderer = new AcpChatWindow.SessionRenderer();
        final javax.swing.JList<AcpSessionItem> list = new javax.swing.JList<>();
        renderer.getListCellRendererComponent(
                list, new AcpSessionItem("opaque", "<html>标题", "now", "猫儿少女.cmo3", "2026-08-25 18:00"), 0, true, false);
        assertEquals("<html>标题", renderer.titleLabel().getText());
        assertEquals("猫儿少女.cmo3", renderer.modelLabel().getText());
        assertEquals("now", renderer.stampLabel().getText());
        assertNull(renderer.modelLabel().getIcon(), "the model line carries plain text only");
        assertEquals(
                renderer.titleLabel().getFont().getFamily(),
                renderer.modelLabel().getFont().getFamily(),
                "title and model share one family so CJK and Latin render at the same size");
        assertEquals(
                renderer.titleLabel().getFont().getFamily(),
                renderer.stampLabel().getFont().getFamily(),
                "the activity stamp follows the row family");
        assertEquals(Boolean.TRUE, renderer.titleLabel().getClientProperty("html.disable"));
        assertEquals(list.getSelectionForeground(), renderer.titleLabel().getForeground());
        assertEquals(javax.swing.SwingConstants.TRAILING, renderer.stampLabel().getHorizontalAlignment());
        assertTrue(renderer.getToolTipText().contains("猫儿少女.cmo3"));
        assertTrue(renderer.getToolTipText().contains("2026-08-25 18:00"));

        renderer.getListCellRendererComponent(list, new AcpSessionItem("plain", "Plain", "5m"), 1, false, false);
        assertEquals("", renderer.modelLabel().getText());
        assertFalse(renderer.modelLabel().isVisible());
    }

    @Test
    void enterSendsWhileShiftAndControlEnterInsertNewlines() {
        final JTextArea input = new JTextArea();
        final AtomicInteger submissions = new AtomicInteger();
        AcpChatWindow.configurePromptKeys(input, submissions::incrementAndGet);

        final Object sendKey = input.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0));
        final Action send = input.getActionMap().get(sendKey);
        assertNotNull(send);
        send.actionPerformed(new java.awt.event.ActionEvent(input, 0, "send"));
        assertEquals(1, submissions.get());

        assertEquals(
                DefaultEditorKit.insertBreakAction,
                input.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK)));
        assertEquals(
                DefaultEditorKit.insertBreakAction,
                input.getInputMap().get(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.CTRL_DOWN_MASK)));
        assertEquals(
                DefaultEditorKit.insertBreakAction,
                input.getInputMap()
                        .get(KeyStroke.getKeyStroke(
                                KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK | InputEvent.CTRL_DOWN_MASK)));

        input.setText("ab");
        input.setCaretPosition(1);
        final Action insertBreak = input.getActionMap().get(DefaultEditorKit.insertBreakAction);
        assertNotNull(insertBreak);
        insertBreak.actionPerformed(new java.awt.event.ActionEvent(input, 0, "newline"));
        assertEquals("a\nb", input.getText());
        assertEquals(1, submissions.get());
    }

    @Test
    void inputMethodCompositionDistinguishesCommittedAndUncommittedText() {
        final AttributedString composed = new AttributedString("中文");
        assertTrue(AcpChatWindow.hasUncommittedText(composed.getIterator(), 0));
        assertFalse(AcpChatWindow.hasUncommittedText(composed.getIterator(), 2));
        assertFalse(AcpChatWindow.hasUncommittedText(null, 0));
    }

    @Test
    void settingsRegistersFallbackUisBeforeComponentConstruction() {
        final javax.swing.UIDefaults defaults = new javax.swing.UIDefaults();
        defaults.put("PanelUI", "test.CustomPanelUI");

        AcpChatWindow.installFallbackSwingUis(defaults);

        assertEquals("test.CustomPanelUI", defaults.get("PanelUI"));
        assertEquals("javax.swing.plaf.basic.BasicTabbedPaneUI", defaults.get("TabbedPaneUI"));
        assertEquals("javax.swing.plaf.basic.BasicScrollPaneUI", defaults.get("ScrollPaneUI"));
        assertEquals("javax.swing.plaf.basic.BasicComboBoxUI", defaults.get("ComboBoxUI"));
        assertEquals("javax.swing.plaf.basic.BasicTextFieldUI", defaults.get("TextFieldUI"));
        assertEquals("javax.swing.plaf.basic.BasicTextAreaUI", defaults.get("TextAreaUI"));
        assertEquals("javax.swing.plaf.basic.BasicListUI", defaults.get("ListUI"));
        assertEquals("javax.swing.plaf.basic.BasicButtonUI", defaults.get("ButtonUI"));

        final Object lafComboUi = javax.swing.UIManager.getLookAndFeelDefaults().get("ComboBoxUI");
        assertNotNull(lafComboUi);
        javax.swing.UIManager.put("ComboBoxUI", null);
        AcpChatWindow.installFallbackSwingUis(javax.swing.UIManager.getDefaults());
        assertEquals(
                lafComboUi,
                javax.swing.UIManager.getDefaults().get("ComboBoxUI"),
                "MultiUIDefaults must keep the active LookAndFeel ComboBoxUI instead of overriding with BasicComboBoxUI");
    }

    @Test
    void preCachesLookAndFeelUiClassesSoIsolatedPluginLoadersResolveTextAreaUi() {
        final javax.swing.UIDefaults defaults = new javax.swing.UIDefaults();
        final String uiClassName = "javax.swing.plaf.basic.BasicTextAreaUI";
        defaults.put("TextAreaUI", uiClassName);
        final ClassLoader isolatedPluginLoader = new ClassLoader(null) {
            @Override
            public Class<?> loadClass(final String name) throws ClassNotFoundException {
                if (uiClassName.equals(name)) {
                    throw new ClassNotFoundException("blocked by plugin boundary: " + name);
                }
                return ClassLoader.getPlatformClassLoader().loadClass(name);
            }
        };

        assertEquals(null, defaults.getUIClass("TextAreaUI", isolatedPluginLoader));

        AcpChatWindow.installFallbackSwingUis(defaults);

        assertEquals(
                javax.swing.plaf.basic.BasicTextAreaUI.class, defaults.getUIClass("TextAreaUI", isolatedPluginLoader));
        assertEquals("javax.swing.plaf.basic.BasicPopupMenuUI", defaults.get("PopupMenuUI"));
    }

    @Test
    void permissionDialogHasAConcreteMinimumSize() {
        final Dimension minimum = AcpChatWindow.permissionDialogMinimum();
        assertTrue(minimum.width >= 460);
        assertTrue(minimum.height >= 200);

        final JPanel panel = new JPanel();
        panel.setSize(12, 0);
        AcpChatWindow.ensureMinimumSize(panel, minimum);
        assertEquals(minimum, panel.getSize());
    }

    @Test
    void turnMeterComputesLiveAndDecodeSpeedsExcludesUserWaitAndCalibratesExactTokens() {
        final java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong(1_000_000_000L);
        final AcpTurnMeter meter = new AcpTurnMeter(clock::get);

        meter.startTurn();
        clock.addAndGet(200_000_000L);
        meter.recordOutputChars(36);
        clock.addAndGet(500_000_000L);
        meter.recordOutputChars(72);
        AcpTurnMeter.Snapshot running = meter.snapshot();
        assertTrue(running.visible());
        assertTrue(running.running());
        assertTrue(running.approximate());
        assertEquals(200L, running.ttftMillis());
        assertTrue(running.liveTokPerSec() > 25.0);
        assertTrue(running.pillText().startsWith("≈"));

        // Pause for 5 seconds on a permission prompt: decode rate must exclude user wait.
        meter.beginUserWait();
        clock.addAndGet(5_000_000_000L);
        meter.endUserWait();
        clock.addAndGet(500_000_000L);
        meter.recordOutputChars(72);
        meter.recordUsageOutputTokens(50L);
        meter.finishTurn();

        final AcpTurnMeter.Snapshot settled = meter.snapshot();
        assertFalse(settled.running());
        assertFalse(settled.approximate());
        assertEquals(50L, settled.outputTokens());
        assertEquals(1_000L, settled.activeMillis());
        assertEquals("50.0 tok/s", settled.pillText());
    }

    @Test
    void planTrackerNormalizesAcpPlansAndClaudeCodexPiTodoPayloads() {
        final AcpPlanTracker tracker = new AcpPlanTracker();
        assertTrue(
                tracker.observeToolInput(
                        "TodoWrite",
                        "{\"todos\":[{\"content\":\"Read model\",\"status\":\"completed\"},{\"content\":\"Edit deformers\",\"activeForm\":\"Editing deformers\",\"status\":\"in_progress\"}]}"));
        assertEquals(2, tracker.items().size());
        assertEquals(AcpPlanTracker.Status.COMPLETED, tracker.items().get(0).status());
        assertEquals("Editing deformers", tracker.items().get(1).displayText());

        assertTrue(tracker.observeToolInput("todo", "{\"action\":\"clear\"}"));
        assertTrue(tracker.items().isEmpty());

        assertTrue(tracker.observeToolInput(
                "todo",
                "{\"action\":\"create\",\"tasks\":[{\"subject\":\"Inspect mesh\"},{\"subject\":\"Apply rig\"}]}"));
        assertTrue(tracker.observeToolInput(
                "todo",
                "{\"action\":\"update\",\"id\":1,\"status\":\"in_progress\",\"activeForm\":\"Inspecting mesh\"}"));
        assertEquals(2, tracker.items().size());
        assertEquals("Inspecting mesh", tracker.items().get(0).displayText());
        assertEquals(AcpPlanTracker.Status.IN_PROGRESS, tracker.items().get(0).status());
    }

    @Test
    void permissionFormatterUnwrapsNestedJsonAndMessageTimestampsUseHostClock() {
        final PluginLocalization i18n = catalog(Map.of(
                "permission.desc.parameters", "Modify model parameters and folders",
                "permission.field.project", "Project",
                "permission.field.operation", "Operation",
                "sender.tool", "Tool",
                "permission.desc.generic", "Run {0}"));
        final AcpListener.PermissionRequest request = new AcpListener.PermissionRequest(
                "turboism: turboism.parameters.structure.apply",
                "other",
                "call-1",
                "{\"message\":\"{\\\"documentId\\\":\\\"document-session-4\\\",\\\"modelId\\\":\\\"model-session-5\\\",\\\"operationId\\\":\\\"setup-eyes\\\",\\\"planId\\\":\\\"90343b91-b50f\\\"}\"}",
                new AcpClient.PermissionOptionSet("allow", null, "reject"));

        final AcpPermissionFormatter.FormattedPermission formatted = AcpPermissionFormatter.format(i18n, request);
        assertEquals("turboism.parameters.structure.apply", AcpPermissionFormatter.approvalKey(request));
        assertEquals("Modify model parameters and folders", formatted.headline());
        assertEquals("turboism.parameters.structure.apply", formatted.toolBadge());
        assertEquals("document-session-4", formatted.summaryRows().get(0).value());
        assertFalse(formatted.rawDetails().contains("\\\"documentId\\\""));
        assertTrue(formatted.rawDetails().contains("\"documentId\": \"document-session-4\""));

        assertEquals(
                "2026/8/27 23:05",
                AcpChatWindow.formatMessageTimestamp(
                        java.time.Instant.parse("2026-08-27T15:05:00Z"),
                        java.time.ZoneId.of("Asia/Shanghai"),
                        Locale.ENGLISH));
    }

    @Test
    void editableModelValuesAndCatalogChoicesRemainOpaque() {
        final JComboBox<AcpConfigOption.Choice> choices = new JComboBox<>();
        choices.setEditable(true);
        choices.getEditor().setItem("custom-model-id");
        assertEquals("custom-model-id", AcpChatWindow.selectedConfigValue(choices));

        choices.addItem(new AcpConfigOption.Choice("opaque-catalog-id", "Display label"));
        choices.setSelectedIndex(0);
        assertEquals("opaque-catalog-id", AcpChatWindow.selectedConfigValue(choices));
    }

    @Test
    void swipeLeftDeletesSessionWithoutSelectingAndShortDragCancels() throws Exception {
        final PluginLocalization i18n = new PluginLocalization() {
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
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
        final java.util.List<String> selected = new java.util.ArrayList<>();
        final java.util.List<String> deleted = new java.util.ArrayList<>();
        AcpMotion.setReduceMotionOverride(true);
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(i18n, "antigravity", "", "");
                try {
                    window.bind(
                            () -> {},
                            ignored -> {},
                            () -> {},
                            (ignoredId, ignoredValue) -> {},
                            () -> {},
                            selected::add,
                            () -> {},
                            () -> {},
                            ignored -> {},
                            () -> {},
                            () -> {},
                            () -> {});
                    window.bindSessionDeletion(deleted::add);
                    window.showHistory(java.util.List.of(), null);
                    window.showSessions(
                            java.util.List.of(
                                    new AcpSessionSummary("s1", "First", "2026-12-13T10:00:00Z"),
                                    new AcpSessionSummary("s2", "Second", "2026-12-13T11:00:00Z")),
                            "s1",
                            true);
                    final javax.swing.JList<?> list =
                            findNamed(window.agentFrameForTest(), "turboism-acp.sessions", javax.swing.JList.class);
                    assertNotNull(list);
                    assertTrue(list.isEnabled());
                    list.setSize(220, 120);
                    list.doLayout();
                    final java.awt.Rectangle secondRow = list.getCellBounds(1, 1);
                    assertNotNull(secondRow);
                    final int rowY = secondRow.y + secondRow.height / 2;

                    // Short drag below threshold must cancel without deleting or switching session.
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            160,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            130,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, 130, rowY, 0);
                    assertTrue(deleted.isEmpty());
                    assertTrue(selected.isEmpty());
                    assertEquals(0, list.getSelectedIndex());

                    // Drag left past threshold reveals delete action; dragging right cancels it.
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            160,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            80,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, 80, rowY, 0);
                    assertTrue(deleted.isEmpty());
                    assertTrue(selected.isEmpty());

                    // Dragging back to the right cancels the revealed delete button.
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            80,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            150,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, 150, rowY, 0);
                    assertTrue(deleted.isEmpty());
                    assertTrue(selected.isEmpty());

                    // Drag left again to reveal delete button, then click the delete pill.
                    // Canceling confirmation snaps the row back without deleting.
                    final java.util.concurrent.atomic.AtomicBoolean approveDelete =
                            new java.util.concurrent.atomic.AtomicBoolean(false);
                    final java.util.List<String> prompted = new java.util.ArrayList<>();
                    window.sessionPresenter.setDeleteSessionConfirmerForTest(item -> {
                        prompted.add(item.sessionId());
                        return approveDelete.get();
                    });
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            160,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            80,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, 80, rowY, 0);
                    assertTrue(deleted.isEmpty());

                    final int deleteButtonX = list.getWidth() - 24;
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            deleteButtonX,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, deleteButtonX, rowY, 0);
                    assertEquals(java.util.List.of("s2"), prompted);
                    assertTrue(deleted.isEmpty());
                    assertFalse(((AcpAnimatedSessionList) list).isSwipeRevealed());

                    // Reveal again and confirm deletion.
                    approveDelete.set(true);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            160,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            80,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, 80, rowY, 0);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            deleteButtonX,
                            rowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, deleteButtonX, rowY, 0);
                    assertEquals(java.util.List.of("s2"), deleted);
                    assertTrue(selected.isEmpty());

                    // Full swipe all the way left must stay in revealed state and never auto-delete.
                    final java.awt.Rectangle firstRow = list.getCellBounds(0, 0);
                    assertNotNull(firstRow);
                    final int firstRowY = firstRow.y + firstRow.height / 2;
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_PRESSED,
                            200,
                            firstRowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(
                            list,
                            java.awt.event.MouseEvent.MOUSE_DRAGGED,
                            20,
                            firstRowY,
                            java.awt.event.InputEvent.BUTTON1_DOWN_MASK);
                    dispatchMouse(list, java.awt.event.MouseEvent.MOUSE_RELEASED, 20, firstRowY, 0);
                    assertEquals(java.util.List.of("s2"), deleted);
                    assertTrue(((AcpAnimatedSessionList) list).isSwipeRevealed());
                } finally {
                    window.dispose();
                }
            });
        } finally {
            AcpMotion.setReduceMotionOverride(null);
        }
    }

    private static void dispatchMouse(
            final java.awt.Component target, final int id, final int x, final int y, final int modifiers) {
        target.dispatchEvent(new java.awt.event.MouseEvent(
                target, id, System.currentTimeMillis(), modifiers, x, y, 1, false, java.awt.event.MouseEvent.BUTTON1));
    }

    private static <T extends java.awt.Component> T findNamed(
            final java.awt.Container root, final String name, final Class<T> type) {
        if (name.equals(root.getName()) && type.isInstance(root)) return type.cast(root);
        for (java.awt.Component child : root.getComponents()) {
            if (name.equals(child.getName()) && type.isInstance(child)) return type.cast(child);
            if (child instanceof java.awt.Container container) {
                final T nested = findNamed(container, name, type);
                if (nested != null) return nested;
            }
        }
        return null;
    }

    @Test
    void unavailableAndBlankSelectionsDoNotEmitConfigValues() {
        final JComboBox<AcpConfigOption.Choice> choices = new JComboBox<>();
        choices.addItem(new AcpConfigOption.Choice("unavailable", "Connect the agent first"));
        choices.setSelectedIndex(0);
        assertEquals(null, AcpChatWindow.selectedConfigValue(choices));

        choices.setEditable(true);
        choices.getEditor().setItem("   ");
        assertEquals(null, AcpChatWindow.selectedConfigValue(choices));
    }

    @Test
    void lifecycleMessagesRecordTransitionsWithoutRepeatingTheSameState() {
        assertTrue(AcpChatWindow.recordLifecycleMessage("", "Connecting to the agent…"));
        assertFalse(AcpChatWindow.recordLifecycleMessage("Connecting to the agent…", "Connecting to the agent…"));
        assertTrue(AcpChatWindow.recordLifecycleMessage(
                "Connecting to the agent…", "The agent started but ACP initialization failed."));
        assertFalse(AcpChatWindow.recordLifecycleMessage(
                "The agent started but ACP initialization failed.",
                "The agent started but ACP initialization failed."));
    }

    @Test
    void transcriptPrefixPruningDoesNotSplitGraphemeClusters() {
        assertEquals(2, AcpChatWindow.safePrefixLength("😀message", 1));
        assertEquals(2, AcpChatWindow.safePrefixLength("ámessage", 1));
        assertEquals(5, AcpChatWindow.safePrefixLength("👩‍💻message", 3));
        assertEquals(3, AcpChatWindow.safePrefixLength("😀message", 3));
    }

    @Test
    void chatWindowDeclaresNoSwingTimerOrTextFadeFields() {
        for (java.lang.reflect.Field field : AcpChatWindow.class.getDeclaredFields()) {
            assertFalse(
                    javax.swing.Timer.class.isAssignableFrom(field.getType()),
                    "AcpChatWindow must remain timer-free, found: " + field.getName());
            assertFalse(
                    field.getType().getSimpleName().contains("Fade"),
                    "AcpChatWindow must not hold text fade timer components, found: " + field.getName());
        }
    }

    @Test
    void statusDotLabelDeclaresNoTimerOrMotionTrackFields() {
        for (java.lang.reflect.Field field : AcpStatusDotLabel.class.getDeclaredFields()) {
            assertFalse(
                    javax.swing.Timer.class.isAssignableFrom(field.getType()),
                    "AcpStatusDotLabel must remain timer-free, found: " + field.getName());
            assertFalse(
                    AcpMotion.Track.class.isAssignableFrom(field.getType()),
                    "AcpStatusDotLabel must not hold AcpMotion.Track timers, found: " + field.getName());
        }
    }

    @Test
    void toolMetadataIsBoundedWithoutSplittingSurrogatePairs() {
        final String prefix = "x".repeat(4095);
        final String bounded = AcpChatWindow.boundedToolMetadata(prefix + "😀suffix");
        assertEquals(4095, bounded.length());
        assertFalse(Character.isHighSurrogate(bounded.charAt(bounded.length() - 1)));
    }

    @Test
    void transcriptImageUtilitiesCopyFullResolutionAndSaveWithExpectedFormat(
            @org.junit.jupiter.api.io.TempDir final java.nio.file.Path directory) throws Exception {
        final var source = new java.awt.image.BufferedImage(640, 480, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        final var base = AcpAttachment.fromClipboard(source);
        final var toolImage = new AcpAttachment(
                "Tool image · abc · reported: capture=c1", base.mimeType(), base.uri(), base.data(), base.byteSize());

        assertEquals("image.png", AcpTranscriptImages.suggestedFileName(toolImage));
        assertEquals(
                directory.resolve("pose.png"), AcpTranscriptImages.ensureExtension(directory.resolve("pose"), "png"));

        final var clipboard = new java.awt.datatransfer.Clipboard("test-image-clipboard");
        final var decoded = AcpTranscriptImages.toBufferedImage(toolImage, null);
        assertEquals(640, decoded.getWidth());
        assertEquals(480, decoded.getHeight());
        AcpTranscriptImages.copyToClipboard(decoded, clipboard);
        assertTrue(clipboard.isDataFlavorAvailable(java.awt.datatransfer.DataFlavor.imageFlavor));
        final var copied = (java.awt.Image) clipboard.getData(java.awt.datatransfer.DataFlavor.imageFlavor);
        assertEquals(640, copied.getWidth(null));

        final var pngOut = directory.resolve("saved.png");
        AcpTranscriptImages.saveToFile(toolImage, null, pngOut);
        assertEquals(640, javax.imageio.ImageIO.read(pngOut.toFile()).getWidth());

        final var jpgOut = directory.resolve("saved.jpg");
        AcpTranscriptImages.saveToFile(toolImage, null, jpgOut);
        assertEquals(640, javax.imageio.ImageIO.read(jpgOut.toFile()).getWidth());
    }

    @Test
    void sanitizeCustomCommandPreservesFullLongCommandAndEscapesControlChars() {
        final String longSegment = "segment/".repeat(40);
        final String raw = "/usr/local/bin/" + longSegment + "agent-cli --flag <html><b>bold</b></html>"
                + "\r\n\t\u001b[31m --tail-arg=secret-check";
        assertTrue(raw.length() > 300);

        final String sanitized = AcpChatWindow.sanitizeCustomCommandForDialog(raw);

        assertFalse(sanitized.endsWith("…"), "long command must not be truncated with an ellipsis");
        assertTrue(sanitized.contains(longSegment), "full command path must be preserved");
        assertTrue(sanitized.contains("<html><b>bold</b></html>"), "literal HTML tags must be preserved");
        assertTrue(sanitized.endsWith("--tail-arg=secret-check"), "trailing arguments must not be dropped");
        assertTrue(sanitized.contains("\\r\\n\\t\\u001b[31m"), "control characters must be visibly escaped");
        assertFalse(sanitized.contains("\r"));
        assertFalse(sanitized.contains("\n"));
        assertFalse(sanitized.contains("\t"));
        assertFalse(sanitized.contains("\u001b"));
    }

    @Test
    void customCommandDialogUsesScrollableWrappingMonospaceAreaAndDefaultsToCancel() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        final String longToken = "a".repeat(320);
        final String command = "/opt/agents/" + longToken + " <html>--exec\n--verify-tail=ok";

        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "antigravity", "", "");
            try {
                final var approvedOnCancel = new java.util.concurrent.atomic.AtomicBoolean(false);
                final javax.swing.JDialog cancelDialog =
                        window.createCustomCommandDialog(window.settingsFrameForTest(), command, approvedOnCancel);
                assertNotNull(cancelDialog);
                try {
                    assertTrue(cancelDialog.isModal());
                    assertEquals(window.settingsFrameForTest(), cancelDialog.getOwner());

                    final javax.swing.JLabel intro = findNamed(
                            cancelDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.intro",
                            javax.swing.JLabel.class);
                    final javax.swing.JLabel question = findNamed(
                            cancelDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.question",
                            javax.swing.JLabel.class);
                    assertNotNull(intro);
                    assertNotNull(question);
                    assertEquals(Boolean.TRUE, intro.getClientProperty("html.disable"));
                    assertEquals(Boolean.TRUE, question.getClientProperty("html.disable"));

                    final JTextArea commandArea = findNamed(
                            cancelDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.command",
                            JTextArea.class);
                    assertNotNull(commandArea);
                    assertFalse(commandArea.isEditable());
                    assertTrue(commandArea.getLineWrap());
                    assertFalse(commandArea.getWrapStyleWord());
                    assertEquals(java.awt.Font.MONOSPACED, commandArea.getFont().getName());
                    assertEquals(0, commandArea.getCaretPosition());
                    assertEquals(AcpChatWindow.sanitizeCustomCommandForDialog(command), commandArea.getText());

                    final javax.swing.JScrollPane scroll = findNamed(
                            cancelDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.scroll",
                            javax.swing.JScrollPane.class);
                    assertNotNull(scroll);
                    assertEquals(
                            javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, scroll.getVerticalScrollBarPolicy());
                    assertEquals(
                            javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER, scroll.getHorizontalScrollBarPolicy());
                    assertEquals(commandArea, scroll.getViewport().getView());
                    assertTrue(scroll.getPreferredSize().height > 0 && scroll.getPreferredSize().height <= 200);

                    final javax.swing.JButton cancelButton = findNamed(
                            cancelDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.cancel",
                            javax.swing.JButton.class);
                    final javax.swing.JButton confirmButton = findNamed(
                            cancelDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.confirm",
                            javax.swing.JButton.class);
                    assertNotNull(cancelButton);
                    assertNotNull(confirmButton);
                    assertEquals(cancelButton, cancelDialog.getRootPane().getDefaultButton());
                    assertNotNull(cancelDialog
                            .getRootPane()
                            .getActionForKeyStroke(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0)));

                    cancelButton.doClick();
                    assertFalse(approvedOnCancel.get());
                } finally {
                    cancelDialog.dispose();
                }

                final var approvedOnConfirm = new java.util.concurrent.atomic.AtomicBoolean(false);
                final javax.swing.JDialog confirmDialog =
                        window.createCustomCommandDialog(window.agentFrameForTest(), command, approvedOnConfirm);
                assertNotNull(confirmDialog);
                try {
                    final javax.swing.JButton confirmButton = findNamed(
                            confirmDialog.getContentPane(),
                            "turboism-acp.confirm-custom-command.confirm",
                            javax.swing.JButton.class);
                    assertNotNull(confirmButton);
                    confirmButton.doClick();
                    assertTrue(approvedOnConfirm.get());
                } finally {
                    confirmDialog.dispose();
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void resolveCustomCommandDialogOwnerPrefersActiveOrSoleVisibleSettingsFrame() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "antigravity", "", "");
            try {
                assertEquals(
                        window.settingsFrameForTest(),
                        window.resolveCustomCommandDialogOwner(true, true, true),
                        "active visible settings frame must own the dialog even when agent frame is visible");
                assertEquals(
                        window.settingsFrameForTest(),
                        window.resolveCustomCommandDialogOwner(true, false, false),
                        "sole visible settings frame must own the dialog");
                assertEquals(
                        window.agentFrameForTest(),
                        window.resolveCustomCommandDialogOwner(true, false, true),
                        "inactive settings frame with visible agent frame should fall back to agent frame");
                assertEquals(window.agentFrameForTest(), window.resolveCustomCommandDialogOwner(false, false, true));
                assertEquals(
                        window.agentFrameForTest(),
                        window.resolveCustomCommandDialogOwner(false, false, false),
                        "when both frames are hidden, owner must fall back to agent frame");

                // Live visibility checks on the actual Swing frames.
                assertEquals(window.agentFrameForTest(), window.resolveCustomCommandDialogOwner());
                window.settingsFrameForTest().setVisible(true);
                assertEquals(window.settingsFrameForTest(), window.resolveCustomCommandDialogOwner());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void sessionRendererShowsPinIconAndPinnedBadgeInTooltipAndAccessibleName() {
        final AcpChatWindow.SessionRenderer renderer = new AcpChatWindow.SessionRenderer("Pinned");
        final javax.swing.JList<AcpSessionItem> list = new javax.swing.JList<>();
        renderer.getListCellRendererComponent(
                list,
                new AcpSessionItem("s1", "Rigging", "now", "hero.cmo3", "2026-08-25 18:00", true),
                0,
                false,
                false);
        assertNotNull(renderer.titleLabel().getIcon());
        assertTrue(renderer.getToolTipText().startsWith("Pinned · Rigging"));
        assertEquals(renderer.getToolTipText(), renderer.getAccessibleContext().getAccessibleName());

        renderer.getListCellRendererComponent(
                list, new AcpSessionItem("s2", "Normal", "5m", "", "", false), 1, false, false);
        assertNull(renderer.titleLabel().getIcon());
        assertFalse(renderer.getToolTipText().contains("Pinned"));
    }

    @Test
    void sessionSearchFiltersByTitleAndModelWithoutSpuriousSelectionAndClearsOnEscape() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "codex", "", "");
            try {
                final AtomicInteger selections = new AtomicInteger();
                window.bind(
                        () -> {},
                        ignored -> {},
                        () -> {},
                        (k, v) -> {},
                        () -> {},
                        ignored -> selections.incrementAndGet(),
                        () -> {},
                        () -> {},
                        ignored -> {},
                        () -> {},
                        () -> {},
                        () -> {});
                window.showSessions(
                        java.util.List.of(
                                new AcpSessionSummary("s1", "Alpha Rig", "2026-08-25T10:00:00Z", "cat.cmo3", true),
                                new AcpSessionSummary("s2", "Beta Physics", "2026-08-25T09:00:00Z", "fox.cmo3", false)),
                        "s1",
                        true);

                final javax.swing.JTextField search = findNamed(
                        window.agentFrameForTest().getContentPane(),
                        "turboism-acp.session-search",
                        javax.swing.JTextField.class);
                final javax.swing.JList<?> list = findNamed(
                        window.agentFrameForTest().getContentPane(), "turboism-acp.sessions", javax.swing.JList.class);
                assertNotNull(search);
                assertNotNull(list);
                assertEquals(2, list.getModel().getSize());
                assertEquals(0, selections.get());

                // Filter by model name (case-insensitive) hiding active session s1.
                search.setText("FOX");
                assertEquals(1, list.getModel().getSize());
                assertEquals("Beta Physics", list.getModel().getElementAt(0).toString());
                assertEquals(-1, list.getSelectedIndex());
                assertEquals(0, selections.get(), "hiding active session must not trigger onSelectSession");

                // Unmatched query yields empty list.
                search.setText("nonexistent-query");
                assertEquals(0, list.getModel().getSize());

                // Escape key clears search and restores active selection without firing onSelectSession.
                final Object escapeKey = search.getInputMap(javax.swing.JComponent.WHEN_FOCUSED)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                assertNotNull(escapeKey);
                search.getActionMap()
                        .get(escapeKey)
                        .actionPerformed(new java.awt.event.ActionEvent(search, 0, "escape"));
                assertEquals("", search.getText());
                assertEquals(2, list.getModel().getSize());
                assertEquals(0, list.getSelectedIndex());
                assertEquals(0, selections.get(), "restoring selection after search clear must not fire callback");
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void sessionContextMenuRenameDialogAndTitleBarExportRespectPromptingState() throws Exception {
        final PluginLocalization i18n = keyEchoLocalization();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(i18n, "codex", "", "");
            try {
                final var pinnedCall = new java.util.concurrent.atomic.AtomicReference<String>();
                final var renamedCall = new java.util.concurrent.atomic.AtomicReference<String>();
                window.bindSessionManagement(
                        (id, title) -> renamedCall.set(id + ":" + title),
                        (id, pinned) -> pinnedCall.set(id + ":" + pinned),
                        (id, cb) -> cb.accept(null));
                window.showHistory(java.util.List.of(), "codex");
                window.showSessions(
                        java.util.List.of(new AcpSessionSummary("s1", "Original", "2026-08-25T10:00:00Z", "", false)),
                        "s1",
                        true);

                final javax.swing.JButton exportButton = findNamed(
                        window.agentFrameForTest().getContentPane(),
                        "turboism-acp.export-session",
                        javax.swing.JButton.class);
                assertNotNull(exportButton);
                assertFalse(exportButton.isEnabled(), "export button must be disabled when transcript has no messages");

                window.appendUser("Hello");
                assertTrue(exportButton.isEnabled(), "export button must enable once transcript has messages");

                final AcpSessionItem item = new AcpSessionItem("s1", "Original", "now", "", "", false);
                final javax.swing.JPopupMenu menu = window.buildSessionContextMenu(item);
                final javax.swing.JMenuItem renameItem =
                        findNamed(menu, "turboism-acp.session-rename-item", javax.swing.JMenuItem.class);
                final javax.swing.JMenuItem pinItem =
                        findNamed(menu, "turboism-acp.session-pin-item", javax.swing.JMenuItem.class);
                final javax.swing.JMenuItem copyItem =
                        findNamed(menu, "turboism-acp.session-copy-markdown-item", javax.swing.JMenuItem.class);
                final javax.swing.JMenuItem exportItem =
                        findNamed(menu, "turboism-acp.session-export-markdown-item", javax.swing.JMenuItem.class);
                final javax.swing.JMenuItem deleteItem =
                        findNamed(menu, "turboism-acp.session-delete-item", javax.swing.JMenuItem.class);
                assertNotNull(renameItem);
                assertNotNull(pinItem);
                assertNotNull(copyItem);
                assertNotNull(exportItem);
                assertNotNull(deleteItem);
                assertTrue(renameItem.isEnabled());
                assertTrue(pinItem.isEnabled());
                assertTrue(deleteItem.isEnabled());

                pinItem.doClick();
                assertEquals("s1:true", pinnedCall.get());

                // Rename dialog rejects blank input and submits normalized title.
                final javax.swing.JDialog dialog = window.createRenameSessionDialog(
                        window.agentFrameForTest(), item, title -> renamedCall.set(title));
                try {
                    final javax.swing.JTextField input = findNamed(
                            dialog.getContentPane(), "turboism-acp.rename-session.input", javax.swing.JTextField.class);
                    final javax.swing.JLabel error = findNamed(
                            dialog.getContentPane(), "turboism-acp.rename-session.error", javax.swing.JLabel.class);
                    final javax.swing.JButton save = findNamed(
                            dialog.getContentPane(), "turboism-acp.rename-session.save", javax.swing.JButton.class);
                    assertNotNull(input);
                    assertNotNull(error);
                    assertNotNull(save);

                    input.setText("   ");
                    save.doClick();
                    assertEquals("session.rename.empty", error.getText());
                    assertNull(renamedCall.get());

                    input.setText("  Updated Title  ");
                    save.doClick();
                    assertEquals("Updated Title", renamedCall.get());
                } finally {
                    dialog.dispose();
                }

                // During prompting, rename/pin/delete and title bar export are disabled.
                window.showPrompting();
                assertFalse(exportButton.isEnabled());
                final javax.swing.JPopupMenu busyMenu = window.buildSessionContextMenu(item);
                assertFalse(findNamed(busyMenu, "turboism-acp.session-rename-item", javax.swing.JMenuItem.class)
                        .isEnabled());
                assertFalse(findNamed(busyMenu, "turboism-acp.session-pin-item", javax.swing.JMenuItem.class)
                        .isEnabled());
                assertFalse(findNamed(busyMenu, "turboism-acp.session-delete-item", javax.swing.JMenuItem.class)
                        .isEnabled());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void inlineSlashFuzzyCompletionReplacesOnlyTokenAndSelectsFirstPlaceholder() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var properties = new java.util.Properties();
        try (var stream =
                getClass().getClassLoader().getResourceAsStream("META-INF/turboism/i18n/messages_zh_Hans.properties")) {
            assertNotNull(stream);
            properties.load(new java.io.InputStreamReader(stream, java.nio.charset.StandardCharsets.UTF_8));
        }
        final Map<String, String> messages = new java.util.HashMap<>();
        properties.forEach((k, v) -> messages.put(k.toString(), v.toString()));
        final PluginLocalization zh = catalog(messages);
        final var config = memoryConfig();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(zh, "codex", "", "");
            try (var settings = new dev.turboism.plugin.acp.support.AcpPluginSettings(
                    config, dev.turboism.test.Stubs.noopLogger())) {
                window.setQuickCommandSettings(settings);
                window.showCommandDescriptors(
                        java.util.List.of(new dev.turboism.plugin.acp.support.AcpSlashCommandSupport.CommandDescriptor(
                                "/review", "<html>Review diff", "<branch>")),
                        false);

                // Verify renderer disables HTML parsing and shows description + hint.
                final var renderer = window.slashCommands.resultsList().getCellRenderer();
                final var item = new AcpSlashCommands.CompletionItem(
                        AcpSlashCommands.SourceKind.AGENT,
                        "/review",
                        "review",
                        "<html>Review diff",
                        "<branch>",
                        "/review ",
                        false);
                final var cell =
                        renderer.getListCellRendererComponent(window.slashCommands.resultsList(), item, 0, true, false);
                final var labels = collectLabels(cell);
                assertTrue(labels.stream()
                        .allMatch(label -> Boolean.TRUE.equals(label.getClientProperty("html.disable"))));
                assertTrue(labels.stream().anyMatch(label -> label.getText().contains("<html>Review diff")));
                assertTrue(labels.stream().anyMatch(label -> label.getText().contains("<branch>")));

                // Verify inline completion with draft prefix + pending attachment + fuzzy query "/plg".
                final AcpAttachment attachment =
                        new AcpAttachment("ref.txt", "text/plain", "file:///tmp/ref.txt", "aGk=", 2);
                window.composerInput.addAttachments(java.util.List.of(attachment));
                window.agentFrame.setSize(960, 680);
                window.agentFrame.setVisible(true);
                window.prompt.requestFocus();

                window.prompt.setText("结合参考图 /plg");
                window.prompt.setCaretPosition(window.prompt.getText().length());
                window.slashCommands.refresh();
                if (window.slashCommands.isPopupVisible()) {
                    assertTrue(window.slashCommands.displayedItems().stream()
                            .anyMatch(c -> "quick.plugin".equals(c.matchName())));
                    assertTrue(window.slashCommands.complete());
                    assertTrue(window.prompt.getText().startsWith("结合参考图 "));
                    assertEquals("<描述插件功能>", window.prompt.getSelectedText());
                    assertEquals(java.util.List.of(attachment), window.attachments());
                }

                // Verify quick command insertion selects first placeholder for all three plugin templates.
                for (String key : java.util.List.of(
                        "quick.plugin.body", "quick.plugin.install.body", "quick.plugin.submit.body")) {
                    window.prompt.setText("");
                    window.composerInput.insertQuickCommand(zh.text(key));
                    final String selected = window.prompt.getSelectedText();
                    assertNotNull(selected, "expected placeholder selected for " + key);
                    assertTrue(selected.startsWith("<") && selected.endsWith(">"), selected);
                    assertEquals(java.util.List.of(attachment), window.attachments());
                }
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void quickCommandSendsWithPendingAttachmentsWhenIdleAndWarnsWhenBusy() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var sent = new java.util.ArrayList<String>();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "codex", "", "");
            try {
                window.onPrompt = sent::add;
                window.showConnected(
                        new AcpClient.AcpAgentInfo("test", "Test", "1.0"),
                        java.util.List.of(),
                        false,
                        AcpClient.McpAttachment.NONE);
                final AcpAttachment attachment =
                        new AcpAttachment("ref.txt", "text/plain", "file:///tmp/ref.txt", "aGk=", 2);
                window.composerInput.addAttachments(java.util.List.of(attachment));
                window.prompt.setText("keep draft");

                // Idle with pending attachments: allowed and clears attachments on showPrompting.
                assertNull(window.composerInput.runQuickCommandFailureKey("Inspect model"));
                assertEquals(java.util.List.of("Inspect model"), sent);
                window.showPrompting();
                assertTrue(window.attachments().isEmpty());
                assertEquals("keep draft", window.prompt.getText());

                // Busy with pending attachments: rejected with explicit busy-attachments key.
                window.pendingAttachments.add(attachment);
                assertEquals(
                        "quick.unavailable-busy-attachments",
                        window.composerInput.runQuickCommandFailureKey("Queued prompt"));
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void quickCommandsEmbedInMainWindowAndBackButtonReturnsToAcp() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var config = memoryConfig();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "codex", "", "");
            try (var settings = new dev.turboism.plugin.acp.support.AcpPluginSettings(
                    config, dev.turboism.test.Stubs.noopLogger())) {
                settings.saveQuickCommands(java.util.List.of(
                        new dev.turboism.plugin.acp.support.AcpQuickCommand("Alpha Rig", "Check <head>"),
                        new dev.turboism.plugin.acp.support.AcpQuickCommand("Beta Texture", "Pack atlas")));
                window.setQuickCommandSettings(settings);

                window.quickCommands.doClick();
                final javax.swing.JTextField search = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.SEARCH_FIELD_NAME,
                        javax.swing.JTextField.class);
                assertNotNull(search);
                assertTrue(javax.swing.SwingUtilities.isDescendingFrom(search, window.agentFrame));
                assertTrue(search.isVisible());
                assertFalse(window.conversation.isVisible());

                search.setText("Alpha");
                final var insertButtons = collectButtons(window.agentFrame.getContentPane()).stream()
                        .filter(button -> AcpQuickCommands.INSERT.equals(button.getText()))
                        .toList();
                assertEquals(1, insertButtons.size(), "search should filter to only the Alpha card");
                insertButtons.get(0).doClick();
                assertEquals("Check <head>", window.prompt.getText());
                assertEquals("<head>", window.prompt.getSelectedText());
                assertTrue(window.conversation.isVisible());
                assertFalse(window.quickCommandsPage.isVisible());

                window.quickCommands.doClick();
                final var removeButtons = collectButtons(window.agentFrame.getContentPane()).stream()
                        .filter(button -> "quick.remove".equals(button.getText()))
                        .toList();
                assertEquals(2, removeButtons.size());
                removeButtons.get(0).doClick(); // switches to confirm
                removeButtons.get(0).doClick(); // deletes and saves
                assertEquals(1, settings.quickCommands().size());

                final javax.swing.JButton back = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.BACK_BUTTON_NAME,
                        javax.swing.JButton.class);
                assertNotNull(back);
                back.doClick();
                assertTrue(window.conversation.isVisible());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void quickCommandsLeaveGuardProtectsUnsavedEditsAndRollsBackSessionSelection() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var config = memoryConfig();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "codex", "", "");
            try (var settings = new dev.turboism.plugin.acp.support.AcpPluginSettings(
                    config, dev.turboism.test.Stubs.noopLogger())) {
                settings.saveQuickCommands(java.util.List.of(
                        new dev.turboism.plugin.acp.support.AcpQuickCommand("Alpha Rig", "Check <head>")));
                window.setQuickCommandSettings(settings);
                window.showConnected(
                        new AcpClient.AcpAgentInfo("codex", "Codex", "1.0"),
                        java.util.List.of(),
                        true,
                        AcpClient.McpAttachment.NONE);
                window.showSessions(
                        java.util.List.of(
                                new AcpSessionSummary("s-1", "First Session", "", ""),
                                new AcpSessionSummary("s-2", "Second Session", "", "")),
                        "s-1",
                        true);

                final AtomicInteger confirmCalls = new AtomicInteger();
                final var allowDiscard = new java.util.concurrent.atomic.AtomicBoolean(false);
                window.setQuickCommandsDiscardConfirmerForTest(() -> {
                    confirmCalls.incrementAndGet();
                    return allowDiscard.get();
                });

                final AtomicInteger newSessionCalls = new AtomicInteger();
                final var selectedSessions = new java.util.ArrayList<String>();
                window.onNewSession = newSessionCalls::incrementAndGet;
                window.onSelectSession = selectedSessions::add;

                // Clean edit + Cancel -> returns to list without confirmation.
                window.quickCommands.doClick();
                final javax.swing.JButton add = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.ADD_BUTTON_NAME,
                        javax.swing.JButton.class);
                assertNotNull(add);
                add.doClick();
                final javax.swing.JButton cleanCancel = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.CANCEL_BUTTON_NAME,
                        javax.swing.JButton.class);
                assertNotNull(cleanCancel);
                cleanCancel.doClick();
                assertEquals(0, confirmCalls.get());
                assertNotNull(findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.SEARCH_FIELD_NAME,
                        javax.swing.JTextField.class));

                // Edit existing command, revert text with whitespace -> Back returns without confirmation.
                final var editButtons = collectButtons(window.agentFrame.getContentPane()).stream()
                        .filter(button -> "quick.edit".equals(button.getText()))
                        .toList();
                assertEquals(1, editButtons.size());
                editButtons.get(0).doClick();
                final javax.swing.JTextField revertedName = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.NAME_FIELD_NAME,
                        javax.swing.JTextField.class);
                assertNotNull(revertedName);
                revertedName.setText("Modified");
                revertedName.setText("  Alpha Rig  ");
                final javax.swing.JButton backOnClean = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.BACK_BUTTON_NAME,
                        javax.swing.JButton.class);
                assertNotNull(backOnClean);
                backOnClean.doClick();
                assertEquals(0, confirmCalls.get());
                assertTrue(window.conversation.isVisible());

                // Dirty edit -> Back, Cancel, New session, and Session switch all prompt and stay on Continue editing.
                window.quickCommands.doClick();
                findNamed(
                                window.agentFrame.getContentPane(),
                                AcpQuickCommands.ADD_BUTTON_NAME,
                                javax.swing.JButton.class)
                        .doClick();
                final javax.swing.JTextField name = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.NAME_FIELD_NAME,
                        javax.swing.JTextField.class);
                final javax.swing.JTextArea body = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.BODY_FIELD_NAME,
                        javax.swing.JTextArea.class);
                assertNotNull(name);
                assertNotNull(body);
                name.setText("Draft Command");
                body.setText("Unsaved prompt content");

                final javax.swing.JButton back = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.BACK_BUTTON_NAME,
                        javax.swing.JButton.class);
                final javax.swing.JButton cancel = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.CANCEL_BUTTON_NAME,
                        javax.swing.JButton.class);
                assertNotNull(back);
                assertNotNull(cancel);

                allowDiscard.set(false);
                back.doClick();
                assertEquals(1, confirmCalls.get());
                assertFalse(window.conversation.isVisible());
                assertEquals("Draft Command", name.getText());
                assertEquals("Unsaved prompt content", body.getText());

                cancel.doClick();
                assertEquals(2, confirmCalls.get());
                assertNotNull(findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.NAME_FIELD_NAME,
                        javax.swing.JTextField.class));

                window.newSession.doClick();
                assertEquals(3, confirmCalls.get());
                assertEquals(0, newSessionCalls.get());
                assertFalse(window.conversation.isVisible());

                window.sessionList.setSelectedIndex(1);
                assertEquals(4, confirmCalls.get());
                assertTrue(selectedSessions.isEmpty());
                assertEquals("s-1", window.sessionList.getSelectedValue().sessionId());
                assertFalse(window.conversation.isVisible());
                assertEquals("Draft Command", name.getText());

                // Confirm discard on session switch -> switches to target session and clears stale leave guard.
                allowDiscard.set(true);
                window.sessionList.setSelectedIndex(1);
                assertEquals(5, confirmCalls.get());
                assertEquals(java.util.List.of("s-2"), selectedSessions);
                assertTrue(window.conversation.isVisible());
                assertNull(window.quickCommandsLeaveGuard);

                // Subsequent New session triggers no extra confirmation.
                window.newSession.doClick();
                assertEquals(5, confirmCalls.get());
                assertEquals(1, newSessionCalls.get());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void quickCommandsEscapeReturnsFromEditToListAndThenToAgentWorkspace() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var config = memoryConfig();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "codex", "", "");
            try (var settings = new dev.turboism.plugin.acp.support.AcpPluginSettings(
                    config, dev.turboism.test.Stubs.noopLogger())) {
                settings.saveQuickCommands(java.util.List.of(
                        new dev.turboism.plugin.acp.support.AcpQuickCommand("Alpha Rig", "Check <head>")));
                window.setQuickCommandSettings(settings);
                window.agentFrame.pack();
                window.agentFrame.setVisible(true);

                final AtomicInteger confirmCalls = new AtomicInteger();
                final var allowDiscard = new java.util.concurrent.atomic.AtomicBoolean(false);
                window.setQuickCommandsDiscardConfirmerForTest(() -> {
                    confirmCalls.incrementAndGet();
                    return allowDiscard.get();
                });

                window.quickCommands.doClick();
                final Object escapeKey = window.quickCommandsPage
                        .getInputMap(javax.swing.JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                        .get(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                assertNotNull(escapeKey, "quickCommandsPage must bind VK_ESCAPE on WHEN_ANCESTOR_OF_FOCUSED_COMPONENT");
                final Action escapeAction =
                        window.quickCommandsPage.getActionMap().get(escapeKey);
                assertNotNull(escapeAction);

                // Enter edit form and type unsaved text.
                findNamed(
                                window.agentFrame.getContentPane(),
                                AcpQuickCommands.ADD_BUTTON_NAME,
                                javax.swing.JButton.class)
                        .doClick();
                final javax.swing.JTextArea body = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.BODY_FIELD_NAME,
                        javax.swing.JTextArea.class);
                assertNotNull(body);
                body.setText("Draft via Esc");

                // Esc with Continue editing stays in edit form.
                allowDiscard.set(false);
                escapeAction.actionPerformed(
                        new java.awt.event.ActionEvent(body, java.awt.event.ActionEvent.ACTION_PERFORMED, "escape"));
                assertEquals(1, confirmCalls.get());
                assertEquals("Draft via Esc", body.getText());
                assertNotNull(findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.BODY_FIELD_NAME,
                        javax.swing.JTextArea.class));

                // Esc with Discard changes returns to list view.
                allowDiscard.set(true);
                escapeAction.actionPerformed(
                        new java.awt.event.ActionEvent(body, java.awt.event.ActionEvent.ACTION_PERFORMED, "escape"));
                assertEquals(2, confirmCalls.get());
                assertFalse(window.conversation.isVisible());
                final javax.swing.JTextField search = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.SEARCH_FIELD_NAME,
                        javax.swing.JTextField.class);
                assertNotNull(search);

                // Second Esc in list view returns to WORKSPACE_AGENT without extra confirmation.
                escapeAction.actionPerformed(
                        new java.awt.event.ActionEvent(search, java.awt.event.ActionEvent.ACTION_PERFORMED, "escape"));
                assertEquals(2, confirmCalls.get());
                assertTrue(window.conversation.isVisible());
                assertFalse(window.quickCommandsPage.isVisible());
                assertNull(window.quickCommandsLeaveGuard);
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void quickCommandsShowsEmptyStateGuidanceWhenAllCommandsRemoved() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var config = memoryConfig();
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "codex", "", "");
            try (var settings = new dev.turboism.plugin.acp.support.AcpPluginSettings(
                    config, dev.turboism.test.Stubs.noopLogger())) {
                settings.saveQuickCommands(java.util.List.of(
                        new dev.turboism.plugin.acp.support.AcpQuickCommand("Only Command", "Do something")));
                window.setQuickCommandSettings(settings);

                window.quickCommands.doClick();
                final var removeButtons = collectButtons(window.agentFrame.getContentPane()).stream()
                        .filter(button -> "quick.remove".equals(button.getText()))
                        .toList();
                assertEquals(1, removeButtons.size());
                removeButtons.get(0).doClick();
                removeButtons.get(0).doClick();
                assertTrue(settings.quickCommands().isEmpty());

                final javax.swing.JLabel emptyLabel = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.EMPTY_STATE_LABEL_NAME,
                        javax.swing.JLabel.class);
                assertNotNull(emptyLabel, "Empty quick commands list should render dedicated empty-state guidance");
                assertEquals("quick.empty", emptyLabel.getText());
                final javax.swing.JButton add = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.ADD_BUTTON_NAME,
                        javax.swing.JButton.class);
                assertNotNull(add);
                assertTrue(add.isVisible());

                // Typing a search query switches to quick.search.empty; clearing restores quick.empty.
                final javax.swing.JTextField search = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.SEARCH_FIELD_NAME,
                        javax.swing.JTextField.class);
                assertNotNull(search);
                search.setText("missing");
                assertNull(findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.EMPTY_STATE_LABEL_NAME,
                        javax.swing.JLabel.class));
                assertTrue(collectLabels(window.agentFrame.getContentPane()).stream()
                        .anyMatch(label -> "quick.search.empty".equals(label.getText())));

                search.setText("");
                final javax.swing.JLabel restoredEmpty = findNamed(
                        window.agentFrame.getContentPane(),
                        AcpQuickCommands.EMPTY_STATE_LABEL_NAME,
                        javax.swing.JLabel.class);
                assertNotNull(restoredEmpty);
                assertEquals("quick.empty", restoredEmpty.getText());
            } finally {
                window.dispose();
            }
        });
    }

    @Test
    void rebuildComposerOptionsReadsDeepSeekSnapshotWithoutSynchronousDiscovery() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final String current = "[\"deepseek-official\",\"deepseek-v4-flash\"]";
        final AcpConfigOption modelOption = new AcpConfigOption(
                "model",
                "Model",
                "model",
                "",
                current,
                java.util.List.of(new AcpConfigOption.Choice(current, "DeepSeek Flash")));
        final var discoveredModel = new NativeCustomModelDiscovery.DiscoveredModel(
                "my-gateway/custom-a", "Custom A", "My Gateway/custom-a");
        final var queuedTasks = new java.util.ArrayDeque<Runnable>();
        final var discoveryCalls = new AtomicInteger();
        final var nextModels = new java.util.concurrent.atomic.AtomicReference<
                java.util.List<NativeCustomModelDiscovery.DiscoveredModel>>(java.util.List.of(discoveredModel));
        final var windowRef = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        final var beforeButtonRef = new java.util.concurrent.atomic.AtomicReference<javax.swing.JButton>();
        final var afterButtonRef = new java.util.concurrent.atomic.AtomicReference<javax.swing.JButton>();

        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "deepseek", "", "");
                windowRef.set(window);
                window.composerOptionsPresenter.configureDeepSeekDiscoveryForTest(queuedTasks::add, () -> {
                    discoveryCalls.incrementAndGet();
                    return nextModels.get();
                });
                window.currentConfigOptions = java.util.List.of(modelOption);
                window.composerOptionsPresenter.rebuildComposerOptions(window.currentConfigOptions);
                assertEquals(0, discoveryCalls.get(), "EDT rebuild must not trigger synchronous DeepSeek discovery");
                assertTrue(queuedTasks.isEmpty(), "direct rebuild must not schedule background discovery");

                // High-frequency UI rebuilds read the memory snapshot without scheduling disk I/O.
                window.showPermissionMode(dev.turboism.plugin.acp.session.AcpChatController.PermissionMode.AUTO);
                window.showTargetSdk(
                        dev.turboism.plugin.acp.support.AcpTargetSdk.SDK_5_3,
                        java.util.List.of(
                                dev.turboism.plugin.acp.support.AcpTargetSdk.AUTO,
                                dev.turboism.plugin.acp.support.AcpTargetSdk.SDK_5_3));
                assertEquals(0, discoveryCalls.get());
                assertTrue(queuedTasks.isEmpty());

                // Event-driven config update queues background refresh without blocking EDT.
                window.showConfigOptions(java.util.List.of(modelOption));
                assertEquals(0, discoveryCalls.get());
                assertEquals(1, queuedTasks.size());
                beforeButtonRef.set(window.composerOptionButtons.get("model"));
                assertNotNull(beforeButtonRef.get());
            });

            // Execute background task off-EDT, then flush EDT to apply snapshot and rebuild.
            final Runnable firstTask = queuedTasks.poll();
            assertNotNull(firstTask);
            firstTask.run();

            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = windowRef.get();
                assertEquals(1, discoveryCalls.get());
                assertEquals(
                        java.util.List.of(discoveredModel), window.composerOptionsPresenter.discoveredDeepSeekModels);
                final javax.swing.JButton rebuiltButton = window.composerOptionButtons.get("model");
                assertNotNull(rebuiltButton);
                org.junit.jupiter.api.Assertions.assertNotSame(beforeButtonRef.get(), rebuiltButton);
                afterButtonRef.set(rebuiltButton);

                final Object popupObj = rebuiltButton.getClientProperty(AcpThemeControls.POPUP_PROPERTY);
                assertTrue(popupObj instanceof javax.swing.JPopupMenu);
                final var menuTexts = new java.util.ArrayList<String>();
                for (java.awt.Component child : ((javax.swing.JPopupMenu) popupObj).getComponents()) {
                    if (child instanceof javax.swing.AbstractButton item) {
                        menuTexts.add(item.getText());
                    }
                }
                assertTrue(
                        menuTexts.contains("Custom A"), "rebuilt model popup should expose discovered DeepSeek model");

                // Refreshing again with an equal snapshot must not trigger a redundant rebuild.
                window.composerOptionsPresenter.refreshDeepSeekModelsAsync();
                assertEquals(1, queuedTasks.size());
            });

            final Runnable secondTask = queuedTasks.poll();
            assertNotNull(secondTask);
            secondTask.run();

            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = windowRef.get();
                assertEquals(2, discoveryCalls.get());
                org.junit.jupiter.api.Assertions.assertSame(
                        afterButtonRef.get(),
                        window.composerOptionButtons.get("model"),
                        "unchanged DeepSeek snapshot must not rebuild composer options");
            });
        } finally {
            final AcpChatWindow window = windowRef.get();
            if (window != null) {
                javax.swing.SwingUtilities.invokeAndWait(window::dispose);
            }
        }
    }

    @Test
    void deepSeekAsyncRefreshDiscardsStaleResultsWhenAgentChangesOrWindowDisposes() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final String current = "[\"deepseek-official\",\"deepseek-v4-flash\"]";
        final AcpConfigOption modelOption = new AcpConfigOption(
                "model",
                "Model",
                "model",
                "",
                current,
                java.util.List.of(new AcpConfigOption.Choice(current, "DeepSeek Flash")));
        final var discoveredModel = new NativeCustomModelDiscovery.DiscoveredModel(
                "my-gateway/stale-model", "Stale Model", "My Gateway/stale-model");

        // Case 1: switching away from deepseek while background discovery is in flight discards the result.
        final var started1 = new java.util.concurrent.CountDownLatch(1);
        final var release1 = new java.util.concurrent.CountDownLatch(1);
        final var finished1 = new java.util.concurrent.CountDownLatch(1);
        final var executor1 = java.util.concurrent.Executors.newSingleThreadExecutor();
        final var window1Ref = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        final var buttonBeforeSwitch = new java.util.concurrent.atomic.AtomicReference<javax.swing.JButton>();
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "deepseek", "", "");
                window1Ref.set(window);
                window.composerOptionsPresenter.configureDeepSeekDiscoveryForTest(executor1, () -> {
                    started1.countDown();
                    try {
                        release1.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } finally {
                        finished1.countDown();
                    }
                    return java.util.List.of(discoveredModel);
                });
                window.showConfigOptions(java.util.List.of(modelOption));
                buttonBeforeSwitch.set(window.composerOptionButtons.get("model"));
            });
            assertTrue(started1.await(5, java.util.concurrent.TimeUnit.SECONDS));
            javax.swing.SwingUtilities.invokeAndWait(() -> window1Ref.get().showAgentSelected("codex"));
            release1.countDown();
            assertTrue(finished1.await(5, java.util.concurrent.TimeUnit.SECONDS));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = window1Ref.get();
                assertTrue(window.composerOptionsPresenter.discoveredDeepSeekModels.isEmpty());
                org.junit.jupiter.api.Assertions.assertSame(
                        buttonBeforeSwitch.get(), window.composerOptionButtons.get("model"));
            });
        } finally {
            release1.countDown();
            final AcpChatWindow window = window1Ref.get();
            if (window != null) {
                javax.swing.SwingUtilities.invokeAndWait(window::dispose);
            }
            executor1.shutdownNow();
        }

        // Case 2: disposing the window while background discovery is in flight discards the result and shuts down.
        final var started2 = new java.util.concurrent.CountDownLatch(1);
        final var release2 = new java.util.concurrent.CountDownLatch(1);
        final var finished2 = new java.util.concurrent.CountDownLatch(1);
        final var executor2 = java.util.concurrent.Executors.newSingleThreadExecutor();
        final var window2Ref = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "deepseek", "", "");
                window2Ref.set(window);
                window.composerOptionsPresenter.configureDeepSeekDiscoveryForTest(executor2, () -> {
                    started2.countDown();
                    try {
                        release2.await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } finally {
                        finished2.countDown();
                    }
                    return java.util.List.of(discoveredModel);
                });
                window.showConfigOptions(java.util.List.of(modelOption));
            });
            assertTrue(started2.await(5, java.util.concurrent.TimeUnit.SECONDS));
            javax.swing.SwingUtilities.invokeAndWait(() -> window2Ref.get().dispose());
            release2.countDown();
            assertTrue(finished2.await(5, java.util.concurrent.TimeUnit.SECONDS));
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                assertTrue(executor2.isShutdown(), "dispose() must shut down the DeepSeek discovery executor");
                assertTrue(window2Ref
                        .get()
                        .composerOptionsPresenter
                        .discoveredDeepSeekModels
                        .isEmpty());
            });
        } finally {
            release2.countDown();
            executor2.shutdownNow();
        }
    }

    @Test
    void deepSeekAsyncRefreshCoalescesBurstEvents() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        final var queuedTasks = new java.util.ArrayDeque<Runnable>();
        final var discoveryCalls = new AtomicInteger();
        final var windowRef = new java.util.concurrent.atomic.AtomicReference<AcpChatWindow>();
        try {
            javax.swing.SwingUtilities.invokeAndWait(() -> {
                final AcpChatWindow window = new AcpChatWindow(keyEchoLocalization(), "deepseek", "", "");
                windowRef.set(window);
                window.composerOptionsPresenter.configureDeepSeekDiscoveryForTest(queuedTasks::add, () -> {
                    final int call = discoveryCalls.incrementAndGet();
                    if (call == 1) {
                        // Trigger another refresh while the first discovery is still running.
                        window.composerOptionsPresenter.refreshDeepSeekModelsAsync();
                    }
                    return java.util.List.of();
                });

                for (int i = 0; i < 5; i++) {
                    window.composerOptionsPresenter.refreshDeepSeekModelsAsync();
                }
                assertEquals(1, queuedTasks.size(), "burst refresh requests must coalesce to one queued task");
            });

            final Runnable first = queuedTasks.poll();
            assertNotNull(first);
            first.run();
            assertEquals(1, discoveryCalls.get());
            assertEquals(1, queuedTasks.size(), "a refresh requested mid-flight must schedule one follow-up pass");

            final Runnable followUp = queuedTasks.poll();
            assertNotNull(followUp);
            followUp.run();
            assertEquals(2, discoveryCalls.get());
            assertTrue(queuedTasks.isEmpty());
        } finally {
            final AcpChatWindow window = windowRef.get();
            if (window != null) {
                javax.swing.SwingUtilities.invokeAndWait(window::dispose);
            }
        }
    }

    private static java.util.List<javax.swing.JLabel> collectLabels(final java.awt.Component root) {
        final var result = new java.util.ArrayList<javax.swing.JLabel>();
        if (root instanceof javax.swing.JLabel label) result.add(label);
        if (root instanceof java.awt.Container container) {
            for (java.awt.Component child : container.getComponents()) {
                result.addAll(collectLabels(child));
            }
        }
        return result;
    }

    private static java.util.List<javax.swing.JButton> collectButtons(final java.awt.Component root) {
        final var result = new java.util.ArrayList<javax.swing.JButton>();
        if (root instanceof javax.swing.JButton button) result.add(button);
        if (root instanceof java.awt.Container container) {
            for (java.awt.Component child : container.getComponents()) {
                result.addAll(collectButtons(child));
            }
        }
        return result;
    }

    private static dev.turboism.sdk.config.PluginConfigRegistry memoryConfig() {
        final var values = new java.util.LinkedHashMap<String, String>();
        return new dev.turboism.sdk.config.PluginConfigRegistry() {
            @Override
            public dev.turboism.sdk.plugin.Registration readScope(final String relativePath) {
                return () -> {};
            }

            @Override
            public dev.turboism.sdk.plugin.Registration writeScope(final String relativePath) {
                return () -> {};
            }

            @Override
            public java.util.Optional<String> readString(final String relativePath, final String key) {
                return java.util.Optional.ofNullable(values.get(key));
            }

            @Override
            public void writeString(final String relativePath, final String key, final String value) {
                values.put(key, value);
            }

            @Override
            public java.util.concurrent.CompletionStage<Void> registerSchema(
                    final dev.turboism.sdk.config.ConfigSchema schema,
                    final java.util.List<dev.turboism.sdk.config.ConfigMigration> migrations) {
                return java.util.concurrent.CompletableFuture.completedFuture(null);
            }

            @Override
            public <T> java.util.concurrent.CompletionStage<dev.turboism.sdk.config.ConfigReadResult<T>> read(
                    final dev.turboism.sdk.config.ConfigKey<T> key) {
                throw new UnsupportedOperationException();
            }

            @Override
            public <T> java.util.concurrent.CompletionStage<dev.turboism.sdk.config.ConfigWriteResult> write(
                    final dev.turboism.sdk.config.ConfigKey<T> key, final T value, final long expectedRevision) {
                throw new UnsupportedOperationException();
            }
        };
    }

    private static PluginLocalization keyEchoLocalization() {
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
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
    }

    private static PluginLocalization catalog(final Map<String, String> entries) {
        return new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return entries.get(key);
            }

            @Override
            public String format(final String key, final Object... arguments) {
                return new MessageFormat(text(key), locale()).format(arguments);
            }

            @Override
            public boolean contains(final String key) {
                return entries.containsKey(key);
            }
        };
    }
}
