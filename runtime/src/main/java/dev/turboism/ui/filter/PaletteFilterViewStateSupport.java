package dev.turboism.ui.filter;

import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.ui.host.LogPaletteHostStructure;
import dev.turboism.ui.host.SharedViewStateAdapter;
import java.awt.Color;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.swing.AbstractButton;
import javax.swing.Icon;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.LookAndFeel;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.tree.TreePath;

/**
 * Package-private collaborator for {@link PaletteFilterHostOperations} owning per-view portal
 * state isolation, widget rebinding, and parameter row selection snapshots.
 */
final class PaletteFilterViewStateSupport {

    private static final String CUBISM_TEXT_SETTER_PROPERTY = "IS_IN_TEXT_SETTER";

    private PaletteFilterViewStateSupport() {}

    static SharedViewStateAdapter createViewStateAdapter(
            final PaletteFilterHostOperations host,
            final PaletteTabInfo.Kind kind,
            final JComponent target,
            final boolean independentFilter) {
        if (kind == null || target == null) {
            return null;
        }
        if (!independentFilter) {
            if (kind == PaletteTabInfo.Kind.PARAMETER && host.parameterRows != null) {
                final PaletteFilterState parameterState =
                        host.states.get(PaletteFilterHostOperations.PaletteKind.PARAMETER);
                if (parameterState != null) {
                    return new ParameterSelectionOnlyAdapter(host, parameterState);
                }
            }
            return null;
        }
        if (kind == PaletteTabInfo.Kind.PARTS) {
            final JTextField nativeField = PaletteComponentFinder.findNativeFilterField(target);
            if (nativeField == null) {
                return null;
            }
            return new PartsNativeSearchAdapter(target, nativeField);
        }
        final PaletteFilterHostOperations.PaletteKind filterKind =
                switch (kind) {
                    case PARAMETER -> PaletteFilterHostOperations.PaletteKind.PARAMETER;
                    case DEFORMER -> PaletteFilterHostOperations.PaletteKind.DEFORMER;
                    case SCENE -> PaletteFilterHostOperations.PaletteKind.SCENE;
                    case LOG -> PaletteFilterHostOperations.PaletteKind.LOG;
                    default -> null;
                };
        if (filterKind == null || !canSupportIndependentFilterKind(host, filterKind)) {
            return null;
        }
        final PaletteFilterRegistry.PaletteFilterContribution contribution = host.highestOrderContribution(filterKind);
        final PaletteFilterState state = host.states.get(filterKind);
        if (state == null || contribution == null) {
            return null;
        }
        ensurePortalBinding(host, state, target);
        return new FilterViewStateAdapter(host, state);
    }

    static boolean canSupportIndependentFilterKind(
            final PaletteFilterHostOperations host, final PaletteFilterHostOperations.PaletteKind kind) {
        return switch (kind) {
            case PARAMETER -> host.parameterRows != null;
            case DEFORMER -> host.nodeSourceUnavailableDiagnostic() == null;
            case SCENE -> host.sceneFilterSink != null;
            case LOG -> true;
        };
    }

    /** Ensures the filter seam references the live widgets currently hosted under {@code target}. */
    static boolean ensurePortalBinding(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final JComponent target) {
        if (state == null || target == null) {
            return false;
        }
        return switch (state.kind) {
            case PARAMETER -> ensureParameterPortalBinding(host, state, target);
            case DEFORMER -> ensureDeformerPortalBinding(state, target);
            case LOG -> ensureLogPortalBinding(state, target);
            case SCENE -> ensureScenePortalBinding(state, target);
        };
    }

    private static boolean ensureParameterPortalBinding(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final JComponent target) {
        boolean needsRefresh = state.rows.isEmpty();
        if (!needsRefresh) {
            for (final ParameterFilterRow row : state.rows) {
                if (!SwingUtilities.isDescendingFrom(row.component(), target)) {
                    needsRefresh = true;
                    break;
                }
            }
        }
        if (!needsRefresh) {
            return false;
        }
        List<ParameterFilterRow> rows = PaletteParameterRows.parameterFilterRows(host, target);
        if (rows.isEmpty()) {
            PaletteParameterRows.replayExistingParameterRows(host);
            rows = PaletteParameterRows.parameterFilterRows(host, target);
        }
        if (rows.isEmpty()) {
            return false;
        }
        state.rows = rows;
        final Set<JComponent> live = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final ParameterFilterRow row : rows) {
            live.add(row.component());
            state.originalRowVisibility.putIfAbsent(
                    row.component(), row.component().isVisible());
        }
        PaletteParameterRows.restoreDiscardedParameterRows(state.originalRowVisibility, live);
        state.parameterFilterStamp = null;
        return true;
    }

    private static boolean ensureDeformerPortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state.table != null
                && state.tree != null
                && state.treeModel != null
                && SwingUtilities.isDescendingFrom(state.table, target)) {
            return false;
        }
        JTable table = PaletteComponentFinder.findTreeTable(
                target, dev.turboism.mapping.profile.CubismPaletteHostProfile.DEFORMER_TABLE_PREFIX);
        if (table == null) {
            table = PaletteComponentFinder.findTable(target);
        }
        if (table == null) {
            return false;
        }
        final JTree tree = PaletteComponentFinder.extractTree(table);
        if (tree == null) {
            return false;
        }
        if (state.filteredTreeModel != null && tree != state.tree) {
            state.filteredTreeModel.dispose();
            state.filteredTreeModel = null;
        }
        state.table = table;
        state.tree = tree;
        state.treeModel = tree.getModel() instanceof FilteredTreeModel existing ? existing.delegate : tree.getModel();
        state.unfilteredExpandedPaths = PaletteTreeFilter.captureExpandedPaths(tree);
        return true;
    }

    private static boolean ensureLogPortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state.sourceTextPane != null
                && state.sourceDoc != null
                && SwingUtilities.isDescendingFrom(state.sourceTextPane, target)) {
            return false;
        }
        JTextPane textPane = LogPaletteHostStructure.findLogTextPane(target);
        if (textPane == null) {
            textPane = PaletteComponentFinder.findTextPane(target);
        }
        if (textPane == null) {
            return false;
        }
        state.sourceTextPane = textPane;
        if (state.sourceDoc == null) {
            state.sourceDoc = textPane.getDocument();
        }
        PaletteLogFilter.installFilteredDocument(state);
        return true;
    }

    private static boolean ensureScenePortalBinding(final PaletteFilterState state, final JComponent target) {
        if (state.table != null && SwingUtilities.isDescendingFrom(state.table, target)) {
            return false;
        }
        final JTable table = PaletteComponentFinder.findTable(target);
        if (table == null) {
            return false;
        }
        state.table = table;
        return true;
    }

    record FilterViewSnapshot(
            String keyword, String fieldText, boolean showInfo, boolean showWarn, boolean showError) {}

    record ButtonVisualState(Icon icon, boolean selected) {}

    record PartsNativeSearchSnapshot(String text, List<ButtonVisualState> buttonStates) {}

    record FilterTransientToken(List<TreePath> deformerExpanded) {}

    record ParameterRowSelectionSnapshot(LookAndFeel lookAndFeel, Map<JComponent, Color> backgrounds) {}

    static ParameterRowSelectionSnapshot captureParameterRowSelection(
            final PaletteFilterHostOperations host, final PaletteFilterState state, final JComponent target) {
        ensureParameterPortalBinding(host, state, target);
        if (state.rows.isEmpty()) {
            return null;
        }
        final Map<JComponent, Color> backgrounds = new IdentityHashMap<>();
        for (final ParameterFilterRow row : state.rows) {
            final JComponent component = row.component();
            recordComponentBackground(component, backgrounds);
            for (int index = 0; index < component.getComponentCount(); index++) {
                if (component.getComponent(index) instanceof JComponent child) {
                    recordComponentBackground(child, backgrounds);
                }
            }
        }
        return new ParameterRowSelectionSnapshot(UIManager.getLookAndFeel(), backgrounds);
    }

    private static void recordComponentBackground(
            final JComponent component, final Map<JComponent, Color> backgrounds) {
        if (component.isBackgroundSet()) {
            final Color color = component.getBackground();
            if (color != null) {
                backgrounds.put(component, color);
            }
        }
    }

    static void applyParameterRowSelection(final Object rawSelection) {
        if (!(rawSelection instanceof ParameterRowSelectionSnapshot snapshot)) {
            return;
        }
        if (snapshot.lookAndFeel() != UIManager.getLookAndFeel()) {
            return;
        }
        for (final Map.Entry<JComponent, Color> entry : snapshot.backgrounds().entrySet()) {
            final JComponent component = entry.getKey();
            final Color desired = entry.getValue();
            if (!Objects.equals(component.getBackground(), desired)) {
                component.setBackground(desired);
            }
        }
    }

    private static final class ParameterSelectionOnlyAdapter implements SharedViewStateAdapter {
        private final PaletteFilterHostOperations host;
        private final PaletteFilterState state;

        ParameterSelectionOnlyAdapter(final PaletteFilterHostOperations host, final PaletteFilterState state) {
            this.host = host;
            this.state = state;
        }

        @Override
        public Object captureViewState(final JComponent target) {
            return null;
        }

        @Override
        public void applyViewState(final JComponent target, final Object stateSnapshot) {
            // Selection-only adapter leaves filter controls untouched.
        }

        @Override
        public Object captureSelectionState(final JComponent target) {
            return captureParameterRowSelection(host, state, target);
        }

        @Override
        public void applySelectionState(final JComponent target, final Object selectionState) {
            applyParameterRowSelection(selectionState);
        }
    }

    private static final class FilterViewStateAdapter implements SharedViewStateAdapter {
        private final PaletteFilterHostOperations host;
        private final PaletteFilterState state;
        private String currentFieldText;
        private boolean closed;

        FilterViewStateAdapter(final PaletteFilterHostOperations host, final PaletteFilterState state) {
            this.host = host;
            this.state = state;
            this.currentFieldText = state.filterBox != null ? state.filterBox.field.getText() : state.filterText;
        }

        private FilterViewSnapshot snapshot() {
            final String liveFieldText = state.filterBox != null ? state.filterBox.field.getText() : currentFieldText;
            currentFieldText = liveFieldText == null ? "" : liveFieldText;
            return new FilterViewSnapshot(
                    PaletteFilterHostOperations.normalize(currentFieldText),
                    currentFieldText,
                    state.showInfo,
                    state.showWarn,
                    state.showError);
        }

        @Override
        public Object captureViewState(final JComponent target) {
            return snapshot();
        }

        @Override
        public boolean isFilterActive(final Object rawState) {
            return rawState instanceof FilterViewSnapshot snap
                    && !snap.keyword().isEmpty();
        }

        @Override
        public void applyViewState(final JComponent target, final Object snapshot) {
            applySnapshot(target, snapshot, false);
        }

        @Override
        public void applyTransientViewState(final JComponent target, final Object snapshot) {
            applySnapshot(target, snapshot, true);
        }

        @Override
        public Object captureTransientState(final JComponent target) {
            final List<TreePath> expanded =
                    state.kind == PaletteFilterHostOperations.PaletteKind.DEFORMER && state.tree != null
                            ? PaletteTreeFilter.captureExpandedPaths(state.tree)
                            : null;
            return new FilterTransientToken(expanded);
        }

        @Override
        public void restoreTransientState(final JComponent target, final Object token) {
            if (state.filterBox != null) {
                state.filterBox.setTransientRenderText(null);
            }
            if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG) {
                PaletteLogFilter.refreshLogLevelButtons(state);
            }
            if (token instanceof FilterTransientToken transientToken
                    && transientToken.deformerExpanded() != null
                    && state.kind == PaletteFilterHostOperations.PaletteKind.DEFORMER
                    && state.tree != null) {
                PaletteTreeFilter.restoreExpandedPaths(state.tree, transientToken.deformerExpanded());
            }
        }

        @Override
        public Object captureSelectionState(final JComponent target) {
            if (state.kind != PaletteFilterHostOperations.PaletteKind.PARAMETER) {
                return null;
            }
            return captureParameterRowSelection(host, state, target);
        }

        @Override
        public void applySelectionState(final JComponent target, final Object selectionState) {
            if (state.kind != PaletteFilterHostOperations.PaletteKind.PARAMETER) {
                return;
            }
            applyParameterRowSelection(selectionState);
        }

        @Override
        public void closeViewStateAdapter(final JComponent target) {
            if (closed) {
                return;
            }
            closed = true;
            if (state.filterBox != null) {
                state.filterBox.setTransientRenderText(null);
            }
            if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG) {
                state.transientLogDoc = null;
                PaletteLogFilter.refreshLogLevelButtons(state);
                PaletteLogFilter.refreshFilteredLogText(state);
            }
        }

        private boolean treeModelReflectsKeyword(final String keyword) {
            if (state.tree == null || state.treeModel == null) {
                return true;
            }
            if (keyword.isEmpty()) {
                return state.tree.getModel() == state.treeModel;
            }
            return state.filteredTreeModel != null
                    && state.tree.getModel() == state.filteredTreeModel
                    && keyword.equals(state.filteredTreeModel.keyword());
        }

        private void syncLiveFilterFieldText(final String desiredText) {
            if (state.filterBox == null) {
                return;
            }
            final String text = desiredText == null ? "" : desiredText;
            if (text.equals(state.filterBox.field.getText())) {
                return;
            }
            host.setApplyingViewState(true);
            try {
                state.filterBox.field.setText(text);
            } finally {
                host.setApplyingViewState(false);
            }
        }

        private void refreshTransientLogButtons(final FilterViewSnapshot snapshot) {
            final boolean dark = dev.turboism.sdk.ui.window.TurboismThemeTokens.isDark();
            if (state.infoButton != null) {
                PaletteLogFilter.refreshLogLevelButton(state.infoButton, LogLevel.INFO, snapshot.showInfo(), dark);
            }
            if (state.warnButton != null) {
                PaletteLogFilter.refreshLogLevelButton(state.warnButton, LogLevel.WARN, snapshot.showWarn(), dark);
            }
            if (state.errorButton != null) {
                PaletteLogFilter.refreshLogLevelButton(state.errorButton, LogLevel.ERROR, snapshot.showError(), dark);
            }
        }

        private void applySnapshot(final JComponent target, final Object rawSnapshot, final boolean transientRender) {
            if (!(rawSnapshot instanceof FilterViewSnapshot snapshot)) {
                return;
            }
            final boolean rebound = ensurePortalBinding(host, state, target);
            if (transientRender) {
                if (state.filterBox != null) {
                    state.filterBox.setTransientRenderText(snapshot.fieldText());
                }
                if (state.kind == PaletteFilterHostOperations.PaletteKind.LOG) {
                    refreshTransientLogButtons(snapshot);
                    PaletteLogFilter.applyTransientLogFilter(
                            state, snapshot.keyword(), snapshot.showInfo(), snapshot.showWarn(), snapshot.showError());
                    return;
                }
            } else {
                if (state.filterBox != null) {
                    state.filterBox.setTransientRenderText(null);
                }
                syncLiveFilterFieldText(snapshot.fieldText());
                if (!rebound && snapshot().equals(snapshot)) {
                    if (state.kind != PaletteFilterHostOperations.PaletteKind.DEFORMER
                            || treeModelReflectsKeyword(snapshot.keyword())) {
                        if (state.kind != PaletteFilterHostOperations.PaletteKind.LOG
                                || state.sourceTextPane == null
                                || state.sourceTextPane.getDocument() != state.transientLogDoc) {
                            return;
                        }
                    }
                }
            }
            state.filterText = snapshot.keyword();
            state.showInfo = snapshot.showInfo();
            state.showWarn = snapshot.showWarn();
            state.showError = snapshot.showError();
            currentFieldText = snapshot.fieldText();
            switch (state.kind) {
                case PARAMETER -> PaletteParameterRows.applyParameterFilter(state, snapshot.fieldText());
                case DEFORMER -> {
                    if (state.tree != null) {
                        PaletteTreeFilter.applyTreeFilter(
                                host, state, state.tree, snapshot.fieldText(), transientRender);
                    }
                }
                case SCENE -> {
                    state.lastKeyword = snapshot.keyword();
                    if (host.sceneFilterSink != null) {
                        host.sceneFilterSink.setSceneFilter(snapshot.keyword());
                    }
                }
                case LOG -> {
                    PaletteLogFilter.refreshLogLevelButtons(state);
                    PaletteLogFilter.refreshFilteredLogText(state);
                    PaletteLogFilter.publishLogFilter(host, state);
                }
            }
        }
    }

    /**
     * Reuses Cubism's native Parts search field and object-type toggle buttons per view without
     * injecting or hiding filter bars.
     */
    static final class PartsNativeSearchAdapter implements SharedViewStateAdapter {
        private JTextField nativeField;
        private List<AbstractButton> toggleButtons;

        PartsNativeSearchAdapter(final JComponent target, final JTextField initialField) {
            this.nativeField = initialField;
            this.toggleButtons = PaletteComponentFinder.findNativeSearchToggleButtons(initialField, target);
        }

        private boolean ensureNativeControls(final JComponent target) {
            if (nativeField == null || !SwingUtilities.isDescendingFrom(nativeField, target)) {
                nativeField = PaletteComponentFinder.findNativeFilterField(target);
                toggleButtons = nativeField == null
                        ? List.of()
                        : PaletteComponentFinder.findNativeSearchToggleButtons(nativeField, target);
            }
            return nativeField != null;
        }

        @Override
        public boolean supportsTransientMirror() {
            return false;
        }

        @Override
        public Object captureViewState(final JComponent target) {
            if (!ensureNativeControls(target)) {
                return null;
            }
            final String text = nativeField.getText() == null ? "" : nativeField.getText();
            final List<ButtonVisualState> states = new ArrayList<>(toggleButtons.size());
            for (final AbstractButton button : toggleButtons) {
                states.add(new ButtonVisualState(button.getIcon(), button.isSelected()));
            }
            return new PartsNativeSearchSnapshot(text, List.copyOf(states));
        }

        @Override
        public void applyViewState(final JComponent target, final Object rawState) {
            if (!(rawState instanceof PartsNativeSearchSnapshot desired) || !ensureNativeControls(target)) {
                return;
            }
            final String currentText = nativeField.getText() == null ? "" : nativeField.getText();
            final boolean textDiffers = !Objects.equals(currentText, desired.text());
            final int buttonCount =
                    Math.min(toggleButtons.size(), desired.buttonStates().size());
            final List<AbstractButton> buttonsToToggle = new ArrayList<>();
            for (int index = 0; index < buttonCount; index++) {
                final AbstractButton button = toggleButtons.get(index);
                final ButtonVisualState targetState = desired.buttonStates().get(index);
                if (button.isEnabled() && buttonDiffers(button, targetState)) {
                    buttonsToToggle.add(button);
                }
            }
            if (!textDiffers && buttonsToToggle.isEmpty()) {
                return;
            }
            if (!buttonsToToggle.isEmpty()) {
                // Update text quietly before clicking native toggle buttons so Parts rebuilds once.
                if (textDiffers) {
                    setTextQuietly(nativeField, desired.text());
                }
                for (final AbstractButton button : buttonsToToggle) {
                    button.doClick(0);
                }
                return;
            }
            nativeField.setText(desired.text());
        }

        private static boolean buttonDiffers(final AbstractButton button, final ButtonVisualState desired) {
            return button.getIcon() != desired.icon() || button.isSelected() != desired.selected();
        }

        private static void setTextQuietly(final JTextField field, final String text) {
            final Object prior = field.getClientProperty(CUBISM_TEXT_SETTER_PROPERTY);
            field.putClientProperty(CUBISM_TEXT_SETTER_PROPERTY, Boolean.TRUE);
            try {
                field.setText(text);
            } finally {
                field.putClientProperty(CUBISM_TEXT_SETTER_PROPERTY, prior);
            }
        }
    }
}
