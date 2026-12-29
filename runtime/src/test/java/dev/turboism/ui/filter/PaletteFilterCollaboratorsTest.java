package dev.turboism.ui.filter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.Map;
import javax.swing.CellRendererPane;
import javax.swing.JComboBox;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTable;
import javax.swing.JToolTip;
import javax.swing.UIManager;
import org.junit.jupiter.api.Test;

/** Unit tests for package-private collaborators extracted from {@link PaletteFilterHostOperations}. */
final class PaletteFilterCollaboratorsTest {

    @Test
    void structureClassifierRejectsTransientComponentsAndPacksDemandMasks() {
        assertTrue(PaletteFilterStructureClassifier.isTransientUiComponent(new JToolTip()));
        assertTrue(PaletteFilterStructureClassifier.isTransientUiComponent(new JPopupMenu()));
        assertTrue(PaletteFilterStructureClassifier.isTransientUiComponent(new CellRendererPane()));
        assertFalse(PaletteFilterStructureClassifier.isTransientUiComponent(new JPanel()));

        assertTrue(PaletteFilterStructureClassifier.isTransientUiAncestor(new JComboBox<>()));
        assertTrue(PaletteFilterStructureClassifier.isTransientUiAncestor(new JTable()));

        final int paramBit =
                PaletteFilterStructureClassifier.kindBit(PaletteFilterHostOperations.PaletteKind.PARAMETER);
        final int logBit = PaletteFilterStructureClassifier.kindBit(PaletteFilterHostOperations.PaletteKind.LOG);
        final int packed = PaletteFilterStructureClassifier.packDemand(paramBit, logBit, paramBit | logBit);
        assertEquals(paramBit, packed & PaletteFilterStructureClassifier.ALL_KINDS_MASK);
        assertEquals(
                logBit,
                (packed >>> PaletteFilterStructureClassifier.DISCOVERY_SHIFT)
                        & PaletteFilterStructureClassifier.ALL_KINDS_MASK);
        assertEquals(
                paramBit | logBit,
                (packed >>> PaletteFilterStructureClassifier.LOCAL_DISCOVERY_SHIFT)
                        & PaletteFilterStructureClassifier.ALL_KINDS_MASK);
    }

    @Test
    void attachmentSupportReportsUnboundResolversFailClosed() {
        try (PaletteFilterHostOperations host = new PaletteFilterHostOperations()) {
            assertEquals(
                    "tree-filter:node-source-unavailable resolver=unbound",
                    PaletteFilterAttachmentSupport.nodeSourceUnavailableDiagnostic(host));
            assertEquals("", PaletteFilterAttachmentSupport.deformerNodeSearchText(host, new Object()));
        }
    }

    @Test
    void viewStateSupportRestoresParameterRowSelectionBackgrounds() {
        final JPanel row = new JPanel();
        row.setBackground(Color.DARK_GRAY);
        final var snapshot = new PaletteFilterViewStateSupport.ParameterRowSelectionSnapshot(
                UIManager.getLookAndFeel(), Map.of(row, Color.BLUE));
        PaletteFilterViewStateSupport.applyParameterRowSelection(snapshot);
        assertEquals(Color.BLUE, row.getBackground());
        assertNull(PaletteFilterViewStateSupport.createViewStateAdapter(
                new PaletteFilterHostOperations(), null, row, true));
    }
}
