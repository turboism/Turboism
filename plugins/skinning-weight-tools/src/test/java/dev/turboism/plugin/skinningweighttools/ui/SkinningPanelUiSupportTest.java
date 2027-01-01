package dev.turboism.plugin.skinningweighttools.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.GlueItem;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.border.EmptyBorder;
import javax.swing.border.TitledBorder;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link SkinningPanelUiSupport}. */
final class SkinningPanelUiSupportTest {

    @Test
    void glueItemRendererFormatsGlueItemAndFallsBackSafelyForNullOrOtherTypes() {
        final DefaultListCellRenderer renderer = SkinningPanelUiSupport.glueItemRenderer();
        final JList<Object> list = new JList<>();
        final GlueItem glue = new GlueItem("Glue_Coat_L", "Coat Left", "Mesh_A", "Mesh_B", 6);

        final Component glueCell = renderer.getListCellRendererComponent(list, glue, 0, false, false);
        assertEquals(
                glue.displayLabel(), assertInstanceOf(JLabel.class, glueCell).getText());

        final Component nullCell = renderer.getListCellRendererComponent(list, null, 1, false, false);
        assertEquals("", assertInstanceOf(JLabel.class, nullCell).getText());

        final Component otherCell = renderer.getListCellRendererComponent(list, "fallback-text", 2, false, false);
        assertEquals("fallback-text", assertInstanceOf(JLabel.class, otherCell).getText());
    }

    @Test
    void enumRendererFormatsEnumValuesAndFallsBackSafelyForNullOrOtherTypes() {
        final DefaultListCellRenderer renderer = SkinningPanelUiSupport.enumRenderer(
                EmptyVertexPolicy.class,
                policy -> policy == EmptyVertexPolicy.REJECT ? "Reject Empty" : "Keep Dominant");
        final JList<Object> list = new JList<>();

        final Component rejectCell =
                renderer.getListCellRendererComponent(list, EmptyVertexPolicy.REJECT, 0, false, false);
        assertEquals("Reject Empty", assertInstanceOf(JLabel.class, rejectCell).getText());

        final Component keepCell =
                renderer.getListCellRendererComponent(list, EmptyVertexPolicy.KEEP_DOMINANT, 1, false, false);
        assertEquals("Keep Dominant", assertInstanceOf(JLabel.class, keepCell).getText());

        final Component nullCell = renderer.getListCellRendererComponent(list, null, 2, false, false);
        assertEquals("", assertInstanceOf(JLabel.class, nullCell).getText());

        final Component otherCell = renderer.getListCellRendererComponent(list, "plain", 3, false, false);
        assertEquals("plain", assertInstanceOf(JLabel.class, otherCell).getText());
    }

    @Test
    void configureSummaryAreaSetsReadOnlyWrappingAndPadding() {
        final JTextArea area = new JTextArea();
        SkinningPanelUiSupport.configureSummaryArea(area);

        assertFalse(area.isEditable());
        assertTrue(area.getLineWrap());
        assertTrue(area.getWrapStyleWord());
        final EmptyBorder border = assertInstanceOf(EmptyBorder.class, area.getBorder());
        assertEquals(new Insets(8, 10, 8, 10), border.getBorderInsets());
    }

    @Test
    void statusHelpersApplyExpectedThemeForegroundAndMessage() {
        final JLabel status = new JLabel();

        SkinningPanelUiSupport.setStatusInfo(status, "Ready");
        assertEquals("Ready", status.getText());
        assertEquals(TurboismThemeTokens.textPrimary(), status.getForeground());

        SkinningPanelUiSupport.setStatusWarning(status, "No selection");
        assertEquals("No selection", status.getText());
        assertEquals(TurboismThemeTokens.warningBanner().foreground(), status.getForeground());

        SkinningPanelUiSupport.setStatusError(status, "Failed");
        assertEquals("Failed", status.getText());
        assertEquals(TurboismThemeTokens.errorBanner().foreground(), status.getForeground());
    }

    @Test
    void addRowAddsLabelAndFieldWithExpectedGridBagConstraints() {
        final GridBagLayout layout = new GridBagLayout();
        final JPanel panel = new JPanel(layout);
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridwidth = 2;
        final JTextField field = new JTextField();

        SkinningPanelUiSupport.addRow(panel, gbc, 3, "Target Mesh", field);

        assertEquals(2, panel.getComponentCount());
        final JLabel label = assertInstanceOf(JLabel.class, panel.getComponent(0));
        assertEquals("Target Mesh", label.getText());
        assertSame(field, panel.getComponent(1));

        final GridBagConstraints labelConstraints = layout.getConstraints(label);
        assertEquals(3, labelConstraints.gridy);
        assertEquals(1, labelConstraints.gridwidth);
        assertEquals(0, labelConstraints.gridx);
        assertEquals(0.0, labelConstraints.weightx);

        final GridBagConstraints fieldConstraints = layout.getConstraints(field);
        assertEquals(3, fieldConstraints.gridy);
        assertEquals(1, fieldConstraints.gridwidth);
        assertEquals(1, fieldConstraints.gridx);
        assertEquals(1.0, fieldConstraints.weightx);

        assertEquals(3, gbc.gridy);
        assertEquals(1, gbc.gridwidth);
        assertEquals(1, gbc.gridx);
        assertEquals(1.0, gbc.weightx);
    }

    @Test
    void buildPreviewSplitPaneAssemblesVerticalSplitWithTitledPreviewCard() {
        final JPanel form = new JPanel();
        final JTextArea summaryArea = new JTextArea();
        final Dimension preferredSize = new Dimension(420, 145);

        final JSplitPane split =
                SkinningPanelUiSupport.buildPreviewSplitPane(form, "Preview", summaryArea, preferredSize, 0.68);

        assertEquals(JSplitPane.VERTICAL_SPLIT, split.getOrientation());
        assertEquals(0.68, split.getResizeWeight());
        assertInstanceOf(EmptyBorder.class, split.getBorder());

        final JScrollPane topScroll = assertInstanceOf(JScrollPane.class, split.getTopComponent());
        assertSame(form, topScroll.getViewport().getView());

        final JPanel previewCard = assertInstanceOf(JPanel.class, split.getBottomComponent());
        assertFalse(previewCard.isOpaque());
        final TitledBorder titledBorder = assertInstanceOf(TitledBorder.class, previewCard.getBorder());
        assertEquals("Preview", titledBorder.getTitle());

        final BorderLayout cardLayout = assertInstanceOf(BorderLayout.class, previewCard.getLayout());
        final JScrollPane previewScroll =
                assertInstanceOf(JScrollPane.class, cardLayout.getLayoutComponent(BorderLayout.CENTER));
        assertEquals(preferredSize, previewScroll.getPreferredSize());
        assertSame(summaryArea, previewScroll.getViewport().getView());
    }

    @Test
    void buildFooterPlacesStatusAtCenterAndActionButtonsInOrderAtEast() {
        final JLabel status = new JLabel("Ready");
        final JButton clear = new JButton("Clear");
        final JButton preview = new JButton("Preview");
        final JButton apply = new JButton("Apply");

        final JPanel footer = SkinningPanelUiSupport.buildFooter(status, clear, preview, apply);

        assertFalse(footer.isOpaque());
        final BorderLayout layout = assertInstanceOf(BorderLayout.class, footer.getLayout());
        assertSame(status, layout.getLayoutComponent(BorderLayout.CENTER));

        final JPanel buttons = assertInstanceOf(JPanel.class, layout.getLayoutComponent(BorderLayout.EAST));
        assertFalse(buttons.isOpaque());
        assertEquals(3, buttons.getComponentCount());
        assertSame(clear, buttons.getComponent(0));
        assertSame(preview, buttons.getComponent(1));
        assertSame(apply, buttons.getComponent(2));
    }
}
