package dev.turboism.shell.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.ui.SwingUiTest;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

@SwingUiTest
class PluginDetailsDialogBuilderFailureDiagnosticTest {

    private static final PluginLocalization I18N = FakePluginContext.passThroughLocalization(Locale.ENGLISH);

    @Test
    void healthyPluginDoesNotRenderFailureDiagnosticSection() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "dialog test requires a display");
        final CorePluginManagement.PluginInfo healthy = new CorePluginManagement.PluginInfo(
                "dev.turboism.healthy",
                "Healthy Plugin",
                "1.0.0",
                "Works fine",
                "ENABLED",
                "ENABLED",
                false,
                Optional.empty(),
                "modeling",
                List.of());
        final RecordingHostOps host = new RecordingHostOps();
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = new PluginDetailsDialogBuilder(I18N, host)
                    .build(CorePluginManagement.PluginDetails.summary(healthy));
            try {
                assertNull(findByName(dialog, PluginDetailsDialogBuilder.FAILURE_DIAGNOSTIC_PANEL_NAME));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void failedPluginRendersInlineDiagnosticsCopiesErrorAndOpensFilteredLogs() throws Exception {
        Assumptions.assumeFalse(GraphicsEnvironment.isHeadless(), "dialog test requires a display");
        final CorePluginManagement.FailureDiagnostic diagnostic = CorePluginManagement.FailureDiagnostic.from(
                "DEPENDENCY_FAILED", "Missing required dependency <dev.turboism.core.extra> >= 2.0.0\nResolved: none");
        final CorePluginManagement.PluginInfo failed = new CorePluginManagement.PluginInfo(
                "dev.turboism.broken",
                "Broken Plugin",
                "1.4.2",
                "Plugin with missing dependency",
                "DEPENDENCY_FAILED",
                "ENABLED",
                false,
                Optional.empty(),
                "workflow",
                List.of(),
                List.of(),
                Optional.empty(),
                Optional.of(diagnostic));
        final RecordingHostOps host = new RecordingHostOps();
        SwingUtilities.invokeAndWait(() -> {
            final JDialog dialog = new PluginDetailsDialogBuilder(I18N, host)
                    .build(CorePluginManagement.PluginDetails.summary(failed));
            try {
                final Component panel = findByName(dialog, PluginDetailsDialogBuilder.FAILURE_DIAGNOSTIC_PANEL_NAME);
                assertNotNull(panel, "Failed plugin must render inline failure diagnostic panel");

                final JTextArea detailArea =
                        (JTextArea) findByName(dialog, PluginDetailsDialogBuilder.FAILURE_DIAGNOSTIC_DETAIL_NAME);
                assertNotNull(detailArea);
                assertFalse(detailArea.isEditable());
                assertTrue(detailArea.getText().contains("Missing required dependency <dev.turboism.core.extra>"));

                final JButton copyButton =
                        (JButton) findByName(dialog, PluginDetailsDialogBuilder.FAILURE_DIAGNOSTIC_COPY_BUTTON_NAME);
                final JLabel copyStatus =
                        (JLabel) findByName(dialog, PluginDetailsDialogBuilder.FAILURE_DIAGNOSTIC_COPY_STATUS_NAME);
                final JButton viewLogsButton = (JButton)
                        findByName(dialog, PluginDetailsDialogBuilder.FAILURE_DIAGNOSTIC_VIEW_LOGS_BUTTON_NAME);
                assertNotNull(copyButton);
                assertNotNull(copyStatus);
                assertNotNull(viewLogsButton);
                assertEquals("", copyStatus.getText());

                copyButton.doClick();
                assertEquals(1, host.copiedTexts.size());
                assertTrue(host.copiedTexts.get(0).contains("dev.turboism.broken"));
                assertTrue(host.copiedTexts.get(0).contains("1.4.2"));
                assertTrue(host.copiedTexts.get(0).contains("DEPENDENCY_FAILED"));
                assertTrue(host.copiedTexts.get(0).contains("Resolved: none"));
                assertFalse(copyStatus.getText().isBlank());

                host.failClipboard.set(true);
                copyButton.doClick();
                assertTrue(copyStatus.getText().contains("plugins.details.failure.copy.failed"));

                viewLogsButton.doClick();
                assertEquals(List.of("dev.turboism.broken"), host.openedLogPluginIds);
            } finally {
                dialog.dispose();
            }
        });
    }

    private static Component findByName(final Component root, final String name) {
        if (name.equals(root.getName())) {
            return root;
        }
        if (root instanceof Container container) {
            for (final Component child : container.getComponents()) {
                final Component found = findByName(child, name);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static final class RecordingHostOps implements PluginDetailsDialogBuilder.HostOps {
        final List<String> copiedTexts = new ArrayList<>();
        final List<String> openedLogPluginIds = new ArrayList<>();
        final AtomicBoolean failClipboard = new AtomicBoolean(false);

        @Override
        public void ensureSwingUis() {}

        @Override
        public JDialog createDialog(final String title, final int width, final int height) {
            final JDialog dialog = new JDialog();
            dialog.setTitle(title);
            dialog.setSize(width, height);
            return dialog;
        }

        @Override
        public JPanel createFormPanel() {
            return new JPanel(new GridBagLayout());
        }

        @Override
        public void addFormRow(final JPanel panel, final int row, final JComponent label, final JComponent value) {
            final GridBagConstraints left = new GridBagConstraints();
            left.gridx = 0;
            left.gridy = row;
            left.insets = new Insets(4, 4, 4, 4);
            panel.add(label, left);
            final GridBagConstraints right = new GridBagConstraints();
            right.gridx = 1;
            right.gridy = row;
            right.weightx = 1.0;
            right.fill = GridBagConstraints.HORIZONTAL;
            right.insets = new Insets(4, 4, 4, 4);
            panel.add(value, right);
        }

        @Override
        public void addFormSection(final JPanel panel, final int row, final JPanel section) {
            final GridBagConstraints constraints = new GridBagConstraints();
            constraints.gridx = 0;
            constraints.gridy = row;
            constraints.gridwidth = 2;
            constraints.weightx = 1.0;
            constraints.fill = GridBagConstraints.HORIZONTAL;
            constraints.insets = new Insets(4, 4, 4, 4);
            panel.add(section, constraints);
        }

        @Override
        public void finishForm(final JPanel panel) {}

        @Override
        public String escapeHtml(final String value) {
            return TurboismCardPageView.escapeHtml(value);
        }

        @Override
        public String renderReadme(final String markdown) {
            return "<html><body>" + TurboismCardPageView.escapeHtml(markdown) + "</body></html>";
        }

        @Override
        public boolean hasPluginSettings(final String pluginId) {
            return false;
        }

        @Override
        public void showPluginSettingsModal(final Window owner, final String pluginId) {}

        @Override
        public void openExternal(final String url) {}

        @Override
        public void openPluginLogs(final String pluginId) {
            openedLogPluginIds.add(pluginId);
        }

        @Override
        public void copyToClipboard(final String text) {
            if (failClipboard.get()) {
                throw new IllegalStateException("clipboard unavailable");
            }
            copiedTexts.add(text);
        }
    }
}
