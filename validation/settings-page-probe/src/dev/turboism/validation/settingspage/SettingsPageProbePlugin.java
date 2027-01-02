package dev.turboism.validation.settingspage;

import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.TurboismPlugin;
import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.MouseWheelEvent;
import java.lang.reflect.InvocationTargetException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractButton;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.SwingUtilities;

/**
 * Task-local exerciser for the Turboism Settings page on an exact 5.3.03 host.
 *
 * <p>It drives the real Swing surface only — Turboism menu, Settings item, Performance tab and the
 * mesh-triangulation toggle — and records the persisted {@code config.json} value after an Apply and
 * after a reopen. It never imports or reflects {@code com.live2d.*} types, never mutates the model,
 * and restores the toggle to its entry state before finishing. The terminal verdict is written to
 * {@code state/dev.turboism.validation.settingspage/settings-result.txt}; the process then exits so
 * the Runner's result protocol owns the lifecycle.</p>
 */
public final class SettingsPageProbePlugin implements TurboismPlugin {

    private static final String RESULT_FILE = "settings-result.txt";
    private static final boolean PERFORMANCE = Boolean.getBoolean("turboism.validation.settingsPerformance");
    private static final boolean EDGE_INDEX = Boolean.getBoolean("turboism.validation.settingsEdgeIndex");
    private static final boolean STARTUP_ONLY = Boolean.getBoolean("turboism.validation.settingsStartupReadOnly");
    private static final boolean PREPARE_TASK_CONFIG =
            Boolean.getBoolean("turboism.validation.settingsPrepareTaskConfig");
    private static final String PREF_KEY = EDGE_INDEX
            ? "meshTriangulationEdgeIndex"
            : PERFORMANCE ? "uniformLocationCache" : "meshTriangulationHashFix";
    private static final String REVIEWED_VERSION = "5.3.03";
    private static final List<String> REVIEWED_HOST_VERSIONS = List.of(
            "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01", "5.1.02",
            "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04");

    private static final long MENU_TIMEOUT_MILLIS = 300_000L;
    private static final long DIALOG_TIMEOUT_MILLIS = 60_000L;
    private static final long MODAL_TIMEOUT_MILLIS = 30_000L;
    private static final long POLL_MILLIS = 500L;
    private static final long EDT_TIMEOUT_MILLIS = 30_000L;
    private static final long SETTLE_MILLIS = 1_000L;

    /** {@code common.turboism}: identical in every shipped catalog. */
    private static final String MENU_ROOT_LABEL = "Turboism";
    /** {@code main-toolbar.settings-menu.label} across all shipped catalogs. */
    private static final Set<String> SETTINGS_ITEM_LABELS = Set.of("Settings", "設定", "설정", "设置");
    /** {@code window.settings.title} across all shipped catalogs. */
    private static final Set<String> SETTINGS_TITLES =
            Set.of("Turboism Settings", "Turboism 設定", "Turboism 설정", "Turboism 设置");
    /** {@code settings.tab.performance} across all shipped catalogs. */
    private static final Set<String> PERFORMANCE_TAB_TITLES = Set.of("Performance", "パフォーマンス", "성능", "性能", "效能");
    /** {@code settings.mesh-triangulation.hash-degeneracy} across all shipped catalogs. */
    private static final Set<String> MESH_TOGGLE_LABELS = Set.of(
            "Fix mesh triangulation hash degeneracy",
            "メッシュ三角分割のハッシュ縮退を修正",
            "メ시 삼각분할 해시 퇴화 수정",
            "修复网格三角化的哈希退化",
            "修復網格三角化的雜湊退化");
    /** {@code settings.mesh-triangulation.edge-index} across all shipped catalogs. */
    private static final Set<String> EDGE_INDEX_LABELS = Set.of(
            "Index mesh triangulation edge lookups",
            "メッシュ三角分割の辺検索を索引化",
            "메시 삼각분할의 엣지 조회 인덱싱",
            "索引网格三角化的边查询",
            "將網格三角化的邊查詢索引化");
    /** {@code common.apply} across all shipped catalogs. */
    private static final Set<String> APPLY_LABELS = Set.of("Apply", "適用", "적용", "应用", "套用");
    /** {@code common.ok} across all shipped catalogs. */
    private static final Set<String> OK_LABELS = Set.of("OK", "確認", "확인", "确定", "確定");
    /** {@code common.cancel} across all shipped catalogs. */
    private static final Set<String> CANCEL_LABELS = Set.of("Cancel", "キャンセル", "취소", "取消");

    private PluginLogger logger;
    private PluginContext context;
    private Path stateDir;
    private Path turboismHome;
    private final List<String> steps = new ArrayList<>();
    private final List<String> failures = new ArrayList<>();
    private final Map<String, String> evidence = new LinkedHashMap<>();
    private final CountDownLatch shutdownLatch = new CountDownLatch(1);

    @Override
    public void init(final PluginContext context) {
        this.context = context;
        this.logger = context.logger();
        this.stateDir = context.paths().stateDir();
        this.turboismHome = stateDir.getParent().getParent();
        final Thread probe = new Thread(this::runProbe, "settings-page-probe");
        probe.setDaemon(true);
        probe.start();
    }

    @Override
    public void enable() {
        logger.info("SETTINGS_PAGE_PROBE_ENABLED");
    }

    @Override
    public void shutdown() {
        shutdownLatch.countDown();
        logger.info("SETTINGS_PAGE_PROBE_SHUTDOWN");
    }

    private void awaitDelayMillis(final long millis) throws InterruptedException {
        if (millis <= 0L) return;
        shutdownLatch.await(millis, TimeUnit.MILLISECONDS);
    }

    private void runProbe() {
        boolean pass = false;
        try {
            // Readiness = the Turboism > Settings menu item rendered and enabled.
            // The preview runtime report is deliberately not a gate for this
            // probe: readiness here is menu rendering, not runtime state.
            // Host identity is already pinned by the runner's exact-JAR gate.
            if (PERFORMANCE && EDGE_INDEX) throw new IllegalArgumentException("settings modes are mutually exclusive");
            if (STARTUP_ONLY && (!EDGE_INDEX || PERFORMANCE)) {
                throw new IllegalArgumentException("read-only startup requires edge-index mode");
            }
            if (PREPARE_TASK_CONFIG) {
                final TaskConfigFixture.Prepared prepared = TaskConfigFixture.prepare(
                        turboismHome,
                        System.getProperty("turboism.validation.settingsTaskConfigExpectedRun"),
                        System.getProperty("turboism.validation.settingsTaskConfigExpectedSha"),
                        EDGE_INDEX,
                        PERFORMANCE,
                        STARTUP_ONLY);
                evidence.put("taskConfigInitiallyWritable", Boolean.toString(prepared.initiallyWritable()));
                evidence.put("taskConfigPrepared", "true");
                evidence.put("taskConfigBeforeSha256", prepared.beforeSha256());
                evidence.put("taskConfigAfterSha256", prepared.afterSha256());
                step("taskConfigFixture", "owner-write-enabled-bytes-unchanged");
            }
            final byte[] startupConfig = STARTUP_ONLY ? Files.readAllBytes(turboismHome.resolve("config.json")) : null;
            evidence.put("preferenceKey", PREF_KEY);
            evidence.put("hostVersion", hostVersionLabel());
            final JMenuItem settingsItem = awaitSettingsItem();
            step("readiness", settingsItem != null ? "menu-ready" : "timeout");
            if (settingsItem == null) {
                failures.add("Turboism settings menu item was not found within " + MENU_TIMEOUT_MILLIS + "ms");
                return;
            }
            if (PERFORMANCE || EDGE_INDEX) awaitModelAndRenderer();
            if (STARTUP_ONLY) {
                final String expected = System.getProperty("turboism.validation.settingsStartupExpectedEdgeIndex", "");
                if (!expected.equals("true") && !expected.equals("false")) {
                    throw new IllegalArgumentException("explicit startup edge preference required");
                }
                final Boolean persisted = persistedValue();
                check(Boolean.valueOf(expected).equals(persisted), "startup preference differs from the leg");
                check(
                        java.util.Arrays.equals(startupConfig, Files.readAllBytes(turboismHome.resolve("config.json"))),
                        "config changed during read-only startup inspection");
                evidence.put("mode", "startup-read-only");
                evidence.put("expectedEdgeIndex", expected);
                evidence.put("persistedEdgeIndex", Objects.toString(persisted));
                evidence.put(
                        "startupConfigSha256",
                        java.util.HexFormat.of()
                                .formatHex(java.security.MessageDigest.getInstance("SHA-256")
                                        .digest(startupConfig)));
                evidence.put("settingsOpened", "false");
                evidence.put("configWritten", "false");
                evidence.put("editorExitOwnedBySceneDriver", "true");
                step("startup", "menu-model-native-frame-and-preference");
            } else {
                runScenario(settingsItem);
            }
            pass = failures.isEmpty();
        } catch (Throwable failure) {
            final Throwable cause =
                    failure instanceof InvocationTargetException invocation && invocation.getCause() != null
                            ? invocation.getCause()
                            : failure;
            failures.add("probe aborted: " + cause.getClass().getSimpleName() + " "
                    + Objects.toString(cause.getMessage(), ""));
        } finally {
            if (!failures.isEmpty()) pass = false;
            if (!writeResult(pass) && STARTUP_ONLY) pass = false;
            logResult(pass);
            if (STARTUP_ONLY) {
                logger.info("SETTINGS_STARTUP_READONLY_" + (pass ? "PASS" : "FAIL"));
            } else {
                try {
                    awaitDelayMillis(SETTLE_MILLIS);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                Runtime.getRuntime().exit(pass ? 0 : 2);
            }
        }
    }

    private void runScenario(final JMenuItem settingsItem) throws Exception {
        // Phase 1: open the real settings dialog and identify the Performance tab control.
        postEdt(settingsItem::doClick);
        final JDialog dialog = awaitSettingsDialog();
        if (dialog == null) {
            failures.add("settings dialog did not appear after clicking the menu item");
            return;
        }
        evidence.put("settingsDialogTitle", safeTitle(dialog));
        final TargetControl first = locateToggle(dialog);
        if (first == null) {
            dumpTabDetails(dialog);
            failures.add("target optimization toggle was not found in the Performance tab");
            closeDialog(dialog);
            return;
        }
        evidence.put("performanceTabIndex", Integer.toString(first.tabIndex));
        evidence.put("performanceTabTitle", first.tabTitle);
        evidence.put("toggleLabel", first.checkbox.getText());
        evidence.put("performanceTabCheckboxes", first.siblingSummary);
        if (EDGE_INDEX) {
            check("triangulation-edge-index".equals(first.checkbox.getName()), "edge-index contribution ID differs");
            check(EDGE_INDEX_LABELS.contains(first.checkbox.getText()), "edge-index label is missing or untranslated");
            evidence.put(
                    "edgeIndexI18nLabelVerified",
                    Boolean.toString(EDGE_INDEX_LABELS.contains(first.checkbox.getText())));
            onEdt(() -> {
                first.checkbox.scrollRectToVisible(new Rectangle(first.checkbox.getSize()));
                return null;
            });
            final boolean visible = onEdtSettled(() -> first.checkbox.isShowing()
                    && first.checkbox.getWidth() > 0
                    && first.checkbox.getHeight() > 0
                    && first.checkbox.getVisibleRect().contains(new Rectangle(first.checkbox.getSize())));
            check(visible, "edge-index checkbox is not fully visible in its actual performance viewport");
            evidence.put("edgeIndexControlVisible", Boolean.toString(visible));
        }

        if (PERFORMANCE) verifyPerformanceViewport(dialog, first);
        final Boolean persistedAtStart = persistedValue();
        final boolean expectedInitial = persistedAtStart == null ? defaultPrefEnabled() : persistedAtStart;
        evidence.put("persistedAtStart", persistedAtStart == null ? "absent" : persistedAtStart.toString());
        final JCheckBox box = first.checkbox;
        final boolean initial = onEdtSettled(box::isSelected);
        evidence.put("initialSelected", Boolean.toString(initial));
        check(
                initial == expectedInitial,
                "initial checkbox state " + initial + " did not match persisted " + expectedInitial);

        // Phase 2: toggle the preference and persist through the real Apply path.
        final boolean proposed = !initial;
        onEdt(() -> {
            box.doClick();
            return null;
        });
        final boolean afterClick = onEdtSettled(box::isSelected);
        check(afterClick == proposed, "checkbox click did not flip the toggle");
        evidence.put("applyButtonFound", Boolean.toString(hasButton(dialog, APPLY_LABELS)));
        postEdt(() -> clickButton(dialog, APPLY_LABELS));
        final String applyMessage = awaitModalMessage();
        evidence.put("applyDialogMessage", applyMessage);
        final Boolean persistedAfterApply = persistedValue();
        evidence.put("persistedAfterApply", persistedAfterApply == null ? "absent" : persistedAfterApply.toString());
        check(
                (persistedAfterApply == null ? defaultPrefEnabled() : persistedAfterApply) == proposed,
                "Apply did not persist " + proposed + " (observed "
                        + (persistedAfterApply == null ? "absent" : persistedAfterApply) + ")");

        if (EDGE_INDEX) snapshotConfig(proposed);

        // Phase 3: cancel an UNSAVED opposite value, not merely an unchanged dialog.
        // Existing modes keep their original scenario; edge-index proves Cancel really
        // discards a pending change instead of relying on Apply's previous save.
        if (EDGE_INDEX)
            onEdt(() -> {
                box.doClick();
                return null;
            });
        onEdt(() -> clickButton(dialog, CANCEL_LABELS));
        awaitHidden(dialog);
        if (EDGE_INDEX) {
            final Boolean afterCancel = persistedValue();
            check(Boolean.valueOf(proposed).equals(afterCancel), "Cancel persisted an unsaved edge-index change");
            evidence.put(
                    "cancelPreservesAppliedValue",
                    Boolean.toString(Boolean.valueOf(proposed).equals(afterCancel)));
        }
        final JMenuItem settingsItemAgain = awaitSettingsItem();
        if (settingsItemAgain == null) {
            failures.add("settings menu item missing when reopening");
            return;
        }
        postEdt(settingsItemAgain::doClick);
        final JDialog reopened = awaitSettingsDialog();
        if (reopened == null) {
            failures.add("settings dialog did not reappear");
            return;
        }
        final TargetControl second = locateToggle(reopened);
        if (second == null) {
            failures.add("target optimization toggle missing after reopen");
            closeDialog(reopened);
            return;
        }
        final JCheckBox restoreBox = second.checkbox;
        final boolean readBack = onEdtSettled(restoreBox::isSelected);
        evidence.put("reopenedSelected", Boolean.toString(readBack));
        check(readBack == proposed, "reopened checkbox state " + readBack + " did not reflect persisted " + proposed);

        // Phase 4: restore the entry value and persist it through the real OK path.
        onEdt(() -> {
            restoreBox.doClick();
            return null;
        });
        evidence.put("okButtonFound", Boolean.toString(hasButton(reopened, OK_LABELS)));
        postEdt(() -> clickButton(reopened, OK_LABELS));
        final String okMessage = awaitModalMessage();
        evidence.put("okDialogMessage", okMessage);
        awaitHidden(reopened);
        final Boolean persistedAtEnd = persistedValue();
        evidence.put("persistedAtEnd", persistedAtEnd == null ? "absent" : persistedAtEnd.toString());
        check(
                (persistedAtEnd == null ? defaultPrefEnabled() : persistedAtEnd) == expectedInitial,
                "restored save did not persist " + expectedInitial + " (observed "
                        + (persistedAtEnd == null ? "absent" : persistedAtEnd) + ")");
        if (EDGE_INDEX) {
            snapshotConfig(expectedInitial);
            // OK must also survive another real dialog creation, not just a file read.
            final JMenuItem item = awaitSettingsItem();
            if (item == null) throw new IllegalStateException("settings item missing after OK");
            postEdt(item::doClick);
            final JDialog finalDialog = awaitSettingsDialog();
            if (finalDialog == null) throw new IllegalStateException("settings dialog missing after OK");
            final TargetControl saved = locateToggle(finalDialog);
            check(
                    saved != null && onEdtSettled(saved.checkbox::isSelected) == expectedInitial,
                    "OK saved value did not survive reopening");
            evidence.put(
                    "reopenedAfterOkSelected",
                    saved == null ? "missing" : Boolean.toString(onEdtSettled(saved.checkbox::isSelected)));
            onEdt(() -> clickButton(finalDialog, CANCEL_LABELS));
            awaitHidden(finalDialog);
        }
        step("scenario", "complete");
    }

    private void snapshotConfig(final boolean expected) throws Exception {
        if (!Boolean.valueOf(expected).equals(persistedValue())) {
            throw new IllegalStateException("cannot snapshot a config that did not persist the UI value");
        }
        Files.createDirectories(stateDir);
        final String name = "edge-index-ui-" + (expected ? "on" : "off") + ".json";
        final Path destination = stateDir.resolve(name);
        Files.copy(turboismHome.resolve("config.json"), destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        final byte[] digest =
                java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(destination));
        evidence.put(
                "uiConfig." + (expected ? "on" : "off") + ".path",
                "state/dev.turboism.validation.settingspage/" + name);
        evidence.put(
                "uiConfig." + (expected ? "on" : "off") + ".sha256",
                java.util.HexFormat.of().formatHex(digest));
    }

    private void awaitModelAndRenderer() throws Exception {
        final long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(180);
        RuntimeException lastFailure = null;
        while (System.nanoTime() < deadline) {
            try {
                final String model = context.cubism().model().active().id().value();
                final Object slot = System.getProperties().get("turboism.uniform-location.stats");
                if (slot instanceof java.util.function.Supplier<?> supplier
                        && supplier.get() instanceof Map<?, ?> counters
                        && counters.get("active") instanceof Number active
                        && active.longValue() == 1
                        && counters.get("completedFrames") instanceof Number frames
                        && frames.longValue() > 0) {
                    evidence.put("activeModel", model);
                    evidence.put("uniformHookInstalled", "true");
                    evidence.put("completedFramesBeforeSettings", frames.toString());
                    return;
                }
            } catch (RuntimeException notReady) {
                // A visible menu can precede completion of the initial model and first paint.
                lastFailure = notReady;
            }
            awaitDelayMillis(POLL_MILLIS);
        }
        throw new IllegalStateException(
                "model and native renderer did not become ready"
                        + (lastFailure == null
                                ? ""
                                : ": " + lastFailure.getClass().getSimpleName() + " "
                                        + Objects.toString(lastFailure.getMessage(), "")),
                lastFailure);
    }

    private void verifyPerformanceViewport(final JDialog dialog, final TargetControl target) throws Exception {
        onEdt(() -> {
            dialog.setSize(620, 340);
            dialog.validate();
            dialog.toFront();
            dialog.requestFocus();
            return null;
        });
        final long activationDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        boolean active = false;
        while (!active && System.nanoTime() < activationDeadline) {
            active = onEdtSettled(dialog::isFocused);
            if (!active) awaitDelayMillis(POLL_MILLIS);
        }
        if (!active) {
            evidence.put("focusDiagnostics", onEdtSettled(() -> {
                StringBuilder details = new StringBuilder();
                for (Window window : Window.getWindows()) {
                    if (!window.isShowing()) continue;
                    if (details.length() > 0) details.append('|');
                    details.append(safeTitle(window))
                            .append(" focused=")
                            .append(window.isFocused())
                            .append(" focusable=")
                            .append(window.isFocusableWindow())
                            .append(" enabled=")
                            .append(window.isEnabled());
                    if (window instanceof java.awt.Dialog value)
                        details.append(" modal=").append(value.isModal());
                }
                return details.toString();
            }));
            throw new IllegalStateException("settings window did not activate before focus test");
        }
        evidence.put("settingsWindowFocused", "true");
        final JScrollPane scroll = onEdtSettled(() -> {
            final Component page = findTabbedPane(dialog).getComponentAt(target.tabIndex);
            if (!(page instanceof JScrollPane pane))
                throw new IllegalStateException("Performance tab has no scroll viewport");
            return pane;
        });
        final AtomicReference<JCheckBox> focusTarget = new AtomicReference<>();
        onEdt(() -> {
            if (!scroll.getVerticalScrollBar().isVisible())
                throw new IllegalStateException("short dialog did not expose overflow");
            final List<JCheckBox> boxes = new ArrayList<>();
            collect(scroll, JCheckBox.class, boxes);
            if (boxes.size() < 5) throw new IllegalStateException("performance controls are missing");
            final JCheckBox incremental = boxes.stream()
                    .filter(box -> "incremental-update".equals(box.getName()))
                    .findFirst()
                    .orElseThrow();
            if (!incremental.isSelected())
                throw new IllegalStateException("incremental-update unexpectedly defaults off");
            evidence.put("incrementalDefaultOn", "true");
            final int initial = scroll.getVerticalScrollBar().getValue();
            scroll.dispatchEvent(new MouseWheelEvent(
                    scroll,
                    MouseWheelEvent.MOUSE_WHEEL,
                    System.currentTimeMillis(),
                    0,
                    20,
                    20,
                    0,
                    false,
                    MouseWheelEvent.WHEEL_UNIT_SCROLL,
                    3,
                    1));
            if (scroll.getVerticalScrollBar().getValue() <= initial)
                throw new IllegalStateException("wheel did not scroll");
            evidence.put("wheelScrolls", "true");
            scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
            final JCheckBox last = boxes.get(boxes.size() - 1);
            focusTarget.set(last);
            Rectangle lastBounds = SwingUtilities.convertRectangle(
                    last.getParent(), last.getBounds(), scroll.getViewport().getView());
            if (!scroll.getViewport().getViewRect().intersects(lastBounds))
                throw new IllegalStateException("last checkbox remains unreachable");
            evidence.put("lastCheckboxReachable", "true");
            final List<JButton> buttons = new ArrayList<>();
            collect(dialog, JButton.class, buttons);
            int actions = 0;
            for (JButton button : buttons) {
                if (APPLY_LABELS.contains(button.getText())
                        || OK_LABELS.contains(button.getText())
                        || CANCEL_LABELS.contains(button.getText())) {
                    if (SwingUtilities.isDescendingFrom(button, scroll))
                        throw new IllegalStateException("dialog action scrolls with settings");
                    Rectangle bounds = SwingUtilities.convertRectangle(
                            button.getParent(), button.getBounds(), dialog.getContentPane());
                    if (!new Rectangle(dialog.getContentPane().getSize()).contains(bounds))
                        throw new IllegalStateException("dialog action is clipped");
                    actions++;
                }
            }
            if (actions != 3) throw new IllegalStateException("expected three fixed dialog actions");
            evidence.put("fixedActionsVisible", "true");
            scroll.getVerticalScrollBar().setValue(0);
            if (!last.requestFocusInWindow()) throw new IllegalStateException("last checkbox focus was refused");
            return null;
        });
        final long focusDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        boolean focusVisible = false;
        while (!focusVisible && System.nanoTime() < focusDeadline) {
            focusVisible = onEdtSettled(() -> {
                final Component focused = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
                        .getFocusOwner();
                if (focused != focusTarget.get() || !SwingUtilities.isDescendingFrom(focused, scroll)) return false;
                Rectangle bounds = SwingUtilities.convertRectangle(
                        focused.getParent(),
                        focused.getBounds(),
                        scroll.getViewport().getView());
                return scroll.getViewport().getViewRect().intersects(bounds);
            });
            if (!focusVisible) awaitDelayMillis(POLL_MILLIS);
        }
        if (!focusVisible) throw new IllegalStateException("keyboard focus remained outside viewport");
        evidence.put("keyboardFocusRevealed", "true");
        onEdt(() -> {
            final JComponent view = (JComponent) scroll.getViewport().getView();
            view.scrollRectToVisible(
                    SwingUtilities.convertRectangle(target.checkbox.getParent(), target.checkbox.getBounds(), view));
            return null;
        });
        evidence.put("shortDialog", "620x340");
    }

    // ------------------------------------------------------------------ readiness

    /**
     * Host version label for evidence: the runner-pinned validation version (the
     * same value the exact JAR identity gate was checked against). Recorded for
     * the result file only; never a gate.
     */
    private String hostVersionLabel() {
        return System.getProperty("turboism.validation.hostVersion", REVIEWED_VERSION);
    }

    static String reviewedHostVersionLabel(final String rawVersion) {
        if (rawVersion != null) {
            final String trimmed = rawVersion.trim();
            if (REVIEWED_HOST_VERSIONS.contains(trimmed)) {
                return trimmed;
            }
            if (trimmed.length() == 4 && trimmed.startsWith("5")) {
                final String dotted = trimmed.charAt(0) + "." + trimmed.charAt(1) + "." + trimmed.substring(2);
                if (REVIEWED_HOST_VERSIONS.contains(dotted)) {
                    return dotted;
                }
            }
        }
        return REVIEWED_VERSION;
    }

    // ------------------------------------------------------------------ Swing driving

    private JMenuItem awaitSettingsItem() throws Exception {
        final long deadline = System.currentTimeMillis() + MENU_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            final JMenuItem item;
            try {
                item = onEdt(this::findSettingsItem);
            } catch (EdtBusy busy) {
                awaitDelayMillis(POLL_MILLIS);
                continue;
            }
            if (item != null && item.isEnabled()) return item;
            awaitDelayMillis(POLL_MILLIS);
        }
        return null;
    }

    /** Finds the Settings item under the Turboism root menu, or anywhere as a fallback. */
    private JMenuItem findSettingsItem() {
        JMenuItem fallback = null;
        for (final Frame frame : Frame.getFrames()) {
            if (!(frame instanceof javax.swing.JFrame swingFrame) || !frame.isVisible()) continue;
            final JMenuBar bar = swingFrame.getJMenuBar();
            if (bar == null) continue;
            for (int index = 0; index < bar.getMenuCount(); index++) {
                final JMenu menu = bar.getMenu(index);
                if (menu == null) continue;
                final JMenuItem found = findItem(menu, SETTINGS_ITEM_LABELS);
                if (found != null && MENU_ROOT_LABEL.equals(menu.getText())) return found;
                if (fallback == null) fallback = found;
            }
        }
        return fallback;
    }

    private static JMenuItem findItem(final JMenu menu, final Set<String> labels) {
        for (int index = 0; index < menu.getMenuComponentCount(); index++) {
            final Component component = menu.getMenuComponent(index);
            if (component instanceof JMenu nested) {
                final JMenuItem found = findItem(nested, labels);
                if (found != null) return found;
            } else if (component instanceof JMenuItem item
                    && item.getText() != null
                    && labels.contains(item.getText())) {
                return item;
            }
        }
        return null;
    }

    private JDialog awaitSettingsDialog() throws Exception {
        final long deadline = System.currentTimeMillis() + DIALOG_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            final JDialog dialog;
            try {
                dialog = onEdt(SettingsPageProbePlugin::findSettingsDialog);
            } catch (EdtBusy busy) {
                awaitDelayMillis(POLL_MILLIS);
                continue;
            }
            if (dialog != null) return dialog;
            awaitDelayMillis(POLL_MILLIS);
        }
        return null;
    }

    private static JDialog findSettingsDialog() {
        JDialog fallback = null;
        for (final Window window : Window.getWindows()) {
            if (!(window instanceof JDialog dialog) || !dialog.isShowing()) continue;
            if (dialog.getTitle() != null && SETTINGS_TITLES.contains(dialog.getTitle())) {
                return dialog;
            }
            if (fallback == null && findTabbedPane(dialog) != null) fallback = dialog;
        }
        return fallback;
    }

    /**
     * Selects the Performance tab and returns the mesh toggle plus a summary of every sibling
     * checkbox, so the evidence records the control in its real tab context.
     */
    private TargetControl locateToggle(final JDialog dialog) throws Exception {
        return onEdtSettled(() -> {
            final JTabbedPane tabs = findTabbedPane(dialog);
            if (tabs == null) return null;
            for (int index = 0; index < tabs.getTabCount(); index++) {
                final String title = tabs.getTitleAt(index);
                if (title == null || !PERFORMANCE_TAB_TITLES.contains(title)) continue;
                tabs.setSelectedIndex(index);
                final Component page = tabs.getComponentAt(index);
                if (!(page instanceof Container container)) continue;
                final List<JCheckBox> boxes = new ArrayList<>();
                collect(container, JCheckBox.class, boxes);
                final StringBuilder summary = new StringBuilder();
                for (final JCheckBox box : boxes) {
                    if (summary.length() > 0) summary.append('|');
                    summary.append(Objects.toString(box.getText(), "?"))
                            .append('=')
                            .append(box.isSelected());
                }
                for (final JCheckBox box : boxes) {
                    if (EDGE_INDEX
                            ? "triangulation-edge-index".equals(box.getName())
                            : PERFORMANCE
                                    ? "uniform-location-cache".equals(box.getName())
                                    : box.getText() != null && MESH_TOGGLE_LABELS.contains(box.getText())) {
                        return new TargetControl(index, title, box, summary.toString());
                    }
                }
            }
            return null;
        });
    }

    private void dumpTabDetails(final JDialog dialog) throws Exception {
        final String detail = onEdtSettled(() -> {
            final JTabbedPane tabs = findTabbedPane(dialog);
            if (tabs == null) return "no-tabbed-pane";
            final StringBuilder out = new StringBuilder();
            for (int index = 0; index < tabs.getTabCount(); index++) {
                if (out.length() > 0) out.append('|');
                out.append(tabs.getTitleAt(index));
            }
            return "tabs=" + out;
        });
        evidence.put("dialogContents", detail);
    }

    private void closeDialog(final JDialog dialog) {
        try {
            onEdt(() -> {
                clickButton(dialog, CANCEL_LABELS);
                if (dialog.isShowing()) dialog.setVisible(false);
                return null;
            });
        } catch (Exception ignored) {
            // Best-effort cleanup; the process exits after the result file anyway.
        }
    }

    private static JTabbedPane findTabbedPane(final Container root) {
        final List<JTabbedPane> found = new ArrayList<>();
        collect(root, JTabbedPane.class, found);
        return found.isEmpty() ? null : found.get(0);
    }

    private static <T extends Component> void collect(final Container root, final Class<T> type, final List<T> out) {
        for (final Component component : root.getComponents()) {
            if (type.isInstance(component)) out.add(type.cast(component));
            if (component instanceof Container nested) collect(nested, type, out);
        }
    }

    private boolean hasButton(final Container root, final Set<String> labels) throws Exception {
        final Boolean found = onEdtSettled(() -> {
            final List<AbstractButton> buttons = new ArrayList<>();
            collect(root, AbstractButton.class, buttons);
            for (final AbstractButton button : buttons) {
                if (button.getText() != null && labels.contains(button.getText())) return true;
            }
            return false;
        });
        return Boolean.TRUE.equals(found);
    }

    private static boolean clickButton(final Container root, final Set<String> labels) {
        final List<AbstractButton> buttons = new ArrayList<>();
        collect(root, AbstractButton.class, buttons);
        for (final AbstractButton button : buttons) {
            if (button.getText() != null
                    && labels.contains(button.getText())
                    && button.isEnabled()
                    && button.isShowing()) {
                button.doClick();
                return true;
            }
        }
        return false;
    }

    /**
     * Waits for the modal save/error message that Apply/OK raise, reads the JOptionPane text, and
     * clicks its button so the blocked EDT action can finish. Returns the observed message, or a
     * timeout marker.
     */
    private String awaitModalMessage() throws Exception {
        final long deadline = System.currentTimeMillis() + MODAL_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            final AtomicReference<JDialog> modal = new AtomicReference<>();
            final AtomicReference<String> message = new AtomicReference<>();
            try {
                onEdt(() -> {
                    for (final Window window : Window.getWindows()) {
                        if (!(window instanceof JDialog dialog) || !dialog.isShowing()) continue;
                        final List<JOptionPane> panes = new ArrayList<>();
                        collect(dialog, JOptionPane.class, panes);
                        if (panes.isEmpty()) continue;
                        modal.set(dialog);
                        message.set(Objects.toString(panes.get(0).getMessage(), ""));
                        return null;
                    }
                    return null;
                });
            } catch (EdtBusy busy) {
                awaitDelayMillis(POLL_MILLIS);
                continue;
            }
            if (modal.get() != null) {
                final JDialog dialog = modal.get();
                postEdt(() -> {
                    final List<JButton> buttons = new ArrayList<>();
                    collect(dialog, JButton.class, buttons);
                    for (final JButton button : buttons) {
                        if (button.isEnabled() && button.isShowing()) {
                            button.doClick();
                            break;
                        }
                    }
                });
                awaitHidden(dialog);
                return message.get();
            }
            awaitDelayMillis(POLL_MILLIS);
        }
        return "modal-timeout";
    }

    private void awaitHidden(final Window window) throws Exception {
        final long deadline = System.currentTimeMillis() + DIALOG_TIMEOUT_MILLIS;
        while (System.currentTimeMillis() < deadline) {
            final Boolean showing;
            try {
                showing = onEdt(window::isShowing);
            } catch (EdtBusy busy) {
                awaitDelayMillis(POLL_MILLIS);
                continue;
            }
            if (showing == null || !showing) return;
            awaitDelayMillis(POLL_MILLIS);
        }
        failures.add("window did not hide: " + safeTitle(window));
    }

    private static String safeTitle(final Window window) {
        return window instanceof JDialog dialog
                ? Objects.toString(dialog.getTitle(), "")
                : window.getClass().getSimpleName();
    }

    // ------------------------------------------------------------------ persisted state

    /**
     * Default enabled state for {@link #PREF_KEY} under {@code optimizationDefaultsVersion = 3}:
     * {@code uniformLocationCache} is in {@code OptimizationCatalog.DEFAULT_OFF_OPTIMIZATIONS},
     * whereas {@code meshTriangulationEdgeIndex} and {@code meshTriangulationHashFix} default on.
     */
    private static boolean defaultPrefEnabled() {
        return !PERFORMANCE;
    }

    /**
     * Reads the preference from the task home's {@code config.json} as the host sees it.
     *
     * @return {@code Boolean.TRUE}/{@code FALSE} for an explicit value, {@code null} when the key
     *     is absent or the file cannot be parsed as containing it
     */
    private Boolean persistedValue() {
        final Path config = turboismHome.resolve("config.json");
        try {
            final String json = Files.readString(config, StandardCharsets.UTF_8);
            final java.util.regex.Matcher matcher = java.util.regex.Pattern.compile(
                            "\"" + PREF_KEY + "\"\\s*:\\s*(true|false)")
                    .matcher(json);
            if (!matcher.find()) return null;
            return Boolean.valueOf(matcher.group(1));
        } catch (java.io.IOException | RuntimeException unreadable) {
            throw new IllegalStateException("task config could not be read", unreadable);
        }
    }

    // ------------------------------------------------------------------ reporting

    private void check(final boolean condition, final String failure) {
        if (!condition) failures.add(failure);
    }

    private void step(final String name, final String detail) {
        steps.add(name + "=" + detail);
        logger.info("SETTINGS_PAGE_PROBE_STEP " + name + " " + detail);
    }

    private boolean writeResult(final boolean pass) {
        final StringBuilder body = new StringBuilder();
        body.append("schemaVersion=1\n");
        body.append("plugin=dev.turboism.validation.settingspage\n");
        body.append("reviewedHostVersion=")
                .append(reviewedHostVersionLabel(hostVersionLabel()))
                .append('\n');
        for (final Map.Entry<String, String> entry : evidence.entrySet()) {
            body.append(entry.getKey())
                    .append('=')
                    .append(entry.getValue().replace('\n', ' '))
                    .append('\n');
        }
        body.append("steps=").append(String.join(",", steps)).append('\n');
        body.append("failures=").append(Integer.toString(failures.size())).append('\n');
        for (int index = 0; index < failures.size(); index++) {
            body.append("failure.")
                    .append(index)
                    .append('=')
                    .append(failures.get(index).replace('\n', ' '))
                    .append('\n');
        }
        body.append("status=").append(pass ? "PASS" : "FAIL").append('\n');
        try {
            Files.createDirectories(stateDir);
            Files.writeString(stateDir.resolve(RESULT_FILE), body.toString(), StandardCharsets.UTF_8);
            return true;
        } catch (java.io.IOException failure) {
            logger.error("SETTINGS_PAGE_PROBE_RESULT_WRITE_FAILED " + failure.getMessage());
            return false;
        }
    }

    private void logResult(final boolean pass) {
        logger.info("SETTINGS_PAGE_PROBE_RESULT status=" + (pass ? "PASS" : "FAIL") + " failures=" + failures.size());
        for (final String failure : failures) {
            logger.warn("SETTINGS_PAGE_PROBE_FAILURE " + failure);
        }
    }

    // ------------------------------------------------------------------ EDT bridge

    private interface EdtCall<T> {
        T run();
    }

    /**
     * The EDT stayed busy past the per-call bound. Poll loops treat this as "not ready yet" and
     * keep waiting inside their own deadline; action calls let it abort the probe.
     */
    private static final class EdtBusy extends RuntimeException {
        EdtBusy(final String message) {
            super(message);
        }
    }

    /**
     * Read-only EDT call that tolerates a busy event queue: retries inside a bounded attempt count.
     * Never use this for mutations — a timed-out runnable may still execute later, so retrying a
     * click could apply it twice.
     */
    private static <T> T onEdtSettled(final EdtCall<T> operation) throws Exception {
        for (int attempt = 0; ; attempt++) {
            try {
                return onEdt(operation);
            } catch (EdtBusy busy) {
                if (attempt >= 9) throw busy;
                new CountDownLatch(1).await(POLL_MILLIS, TimeUnit.MILLISECONDS);
            }
        }
    }

    private static <T> T onEdt(final EdtCall<T> operation) throws Exception {
        Objects.requireNonNull(operation, "operation");
        if (SwingUtilities.isEventDispatchThread()) return operation.run();
        final CountDownLatch completed = new CountDownLatch(1);
        final AtomicReference<T> value = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        SwingUtilities.invokeLater(() -> {
            try {
                value.set(operation.run());
            } catch (Throwable throwable) {
                failure.set(throwable);
            } finally {
                completed.countDown();
            }
        });
        try {
            if (!completed.await(EDT_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS)) {
                throw new EdtBusy("EDT operation timed out");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        if (failure.get() != null) throw new InvocationTargetException(failure.get());
        return value.get();
    }

    /** Fire-and-forget EDT post for actions that may open a nested modal loop. */
    private static void postEdt(final Runnable operation) {
        SwingUtilities.invokeLater(operation);
    }

    private record TargetControl(int tabIndex, String tabTitle, JCheckBox checkbox, String siblingSummary) {}
}
