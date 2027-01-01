package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyResult;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyTarget;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

/**
 * Package-private formatting, filtering, lookup, and cell-renderer helpers shared by
 * {@link ParameterBookmarkPanel}.
 */
final class ParameterBookmarkFormatters {

    private ParameterBookmarkFormatters() {}

    static boolean matchesQuery(final ParameterBookmarkSnapshot label, final String query) {
        if (query.isEmpty()) {
            return true;
        }
        if (label.title().toLowerCase(Locale.ROOT).contains(query)) {
            return true;
        }
        for (final ParameterId paramId : label.paramIds()) {
            if (paramId.value().toLowerCase(Locale.ROOT).contains(query)) {
                return true;
            }
        }
        return false;
    }

    static Optional<AnimationTrack> findTrackByGuid(final List<AnimationTrack> tracks, final String trackGuid) {
        if (tracks == null) {
            return Optional.empty();
        }
        for (final AnimationTrack track : tracks) {
            if (Objects.equals(track.guid(), trackGuid)) {
                return Optional.of(track);
            }
            final Optional<AnimationTrack> childMatch = findTrackByGuid(track.children(), trackGuid);
            if (childMatch.isPresent()) {
                return childMatch;
            }
        }
        return Optional.empty();
    }

    static Set<ParameterId> collectTrackParameters(final AnimationScene scene, final CarrierTrackItem selectedTrack) {
        final Set<ParameterId> params = new LinkedHashSet<>();
        if (selectedTrack == null) {
            return params;
        }
        findTrackByGuid(scene.tracks(), selectedTrack.trackGuid()).ifPresent(track -> {
            for (final AnimationAttribute attr : track.attributes()) {
                attr.parameterId().ifPresent(params::add);
            }
        });
        for (final ParameterBookmarkSnapshot label : selectedTrack.snapshot().labels()) {
            params.addAll(label.paramIds());
        }
        return params;
    }

    static int[] matchingParameterIndices(
            final DefaultListModel<ParameterId> parameterModel, final List<ParameterId> paramIds) {
        final Set<ParameterId> pinned = new LinkedHashSet<>(paramIds);
        final List<Integer> indices = new ArrayList<>();
        for (int i = 0; i < parameterModel.getSize(); i++) {
            if (pinned.contains(parameterModel.getElementAt(i))) {
                indices.add(i);
            }
        }
        return indices.stream().mapToInt(Integer::intValue).toArray();
    }

    static JPanel buildEditorPanel(
            final Function<String, String> text,
            final JTextField titleField,
            final JList<ParameterId> parameterList,
            final JButton createLabelButton,
            final JButton renameLabelButton,
            final JButton updateParamsButton) {
        final JPanel editorPanel = new JPanel(new GridBagLayout());
        editorPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.editor.title")));
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.anchor = GridBagConstraints.WEST;

        gbc.gridx = 0;
        gbc.gridy = 0;
        editorPanel.add(new JLabel(text.apply("tab.bookmarks.editor.titleLabel")), gbc);

        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        editorPanel.add(titleField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        parameterList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        parameterList.setCellRenderer(new ParameterIdRenderer());
        final JScrollPane paramScroll = new JScrollPane(parameterList);
        paramScroll.setPreferredSize(new Dimension(260, 100));
        paramScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.editor.paramsLabel")));
        editorPanel.add(paramScroll, gbc);

        gbc.gridy = 2;
        gbc.weighty = 0.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        final JPanel editorButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        editorButtons.add(createLabelButton);
        editorButtons.add(renameLabelButton);
        editorButtons.add(updateParamsButton);
        editorPanel.add(editorButtons, gbc);
        return editorPanel;
    }

    static JPanel buildCopyPanel(
            final Function<String, String> text,
            final JCheckBox copySelectedOnlyCheckbox,
            final JComboBox<ParameterBookmarkConflictPolicy> conflictPolicyCombo,
            final JList<CarrierTrackItem> targetTrackList,
            final JButton copyLabelsButton) {
        final JPanel copyPanel = new JPanel(new GridBagLayout());
        copyPanel.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.copy.title")));
        final GridBagConstraints cg = new GridBagConstraints();
        cg.insets = new Insets(3, 4, 3, 4);
        cg.anchor = GridBagConstraints.WEST;

        cg.gridx = 0;
        cg.gridy = 0;
        cg.gridwidth = 2;
        copyPanel.add(copySelectedOnlyCheckbox, cg);

        cg.gridy = 1;
        cg.gridwidth = 1;
        copyPanel.add(new JLabel(text.apply("tab.bookmarks.copy.policyLabel")), cg);

        cg.gridx = 1;
        cg.weightx = 1.0;
        cg.fill = GridBagConstraints.HORIZONTAL;
        copyPanel.add(conflictPolicyCombo, cg);

        cg.gridx = 0;
        cg.gridy = 2;
        cg.gridwidth = 2;
        cg.weightx = 1.0;
        cg.weighty = 1.0;
        cg.fill = GridBagConstraints.BOTH;
        targetTrackList.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        final JScrollPane targetScroll = new JScrollPane(targetTrackList);
        targetScroll.setPreferredSize(new Dimension(260, 72));
        targetScroll.setBorder(BorderFactory.createTitledBorder(text.apply("tab.bookmarks.copy.targetsLabel")));
        copyPanel.add(targetScroll, cg);

        cg.gridy = 3;
        cg.weighty = 0.0;
        cg.fill = GridBagConstraints.NONE;
        cg.anchor = GridBagConstraints.EAST;
        copyPanel.add(copyLabelsButton, cg);
        return copyPanel;
    }

    static String formatCopyResult(
            final ParameterBookmarkSceneSnapshot snapshot,
            final ParameterBookmarkCopyResult result,
            final Function<String, String> text) {
        final Map<String, String> trackNamesByGuid = new LinkedHashMap<>();
        if (snapshot != null) {
            for (final ParameterBookmarkTrackSnapshot track : snapshot.tracks()) {
                trackNamesByGuid.put(track.trackGuid(), track.trackName());
            }
        }
        final StringBuilder sb = new StringBuilder();
        sb.append(MessageFormat.format(
                text.apply("tab.bookmarks.copy.resultHeader"),
                String.valueOf(result.copiedCount()),
                String.valueOf(result.skippedCount()),
                String.valueOf(result.targets().size())));
        for (final ParameterBookmarkCopyTarget target : result.targets()) {
            final String displayName = trackNamesByGuid.getOrDefault(target.trackGuid(), target.trackGuid());
            sb.append("\n\n")
                    .append("• ")
                    .append(displayName)
                    .append(" [")
                    .append(target.trackGuid())
                    .append(']');
            sb.append('\n')
                    .append("  ")
                    .append(MessageFormat.format(
                            text.apply("tab.bookmarks.copy.resultCopied"),
                            formatStringList(target.copiedTitles(), text)));
            if (!target.skippedReasons().isEmpty()) {
                sb.append('\n')
                        .append("  ")
                        .append(MessageFormat.format(
                                text.apply("tab.bookmarks.copy.resultSkipped"),
                                formatStringList(target.skippedReasons(), text)));
            }
            if (!target.missingParameters().isEmpty()) {
                final List<String> missingIds = target.missingParameters().stream()
                        .map(ParameterId::value)
                        .toList();
                sb.append('\n')
                        .append("  ")
                        .append(MessageFormat.format(
                                text.apply("tab.bookmarks.copy.resultMissing"), formatStringList(missingIds, text)));
            }
        }
        return sb.toString();
    }

    private static String formatStringList(final List<String> items, final Function<String, String> text) {
        if (items == null || items.isEmpty()) {
            return text.apply("tab.bookmarks.none");
        }
        return String.join(", ", items);
    }

    record CarrierTrackItem(ParameterBookmarkTrackSnapshot snapshot, Function<String, String> text) {
        String trackGuid() {
            return snapshot.trackGuid();
        }

        String displayName() {
            return snapshot.trackName().isBlank() ? snapshot.trackGuid() : snapshot.trackName();
        }

        @Override
        public String toString() {
            return MessageFormat.format(
                    text.apply("tab.bookmarks.trackItem"),
                    displayName(),
                    String.valueOf(snapshot.labels().size()));
        }
    }

    record BookmarkItem(ParameterBookmarkSnapshot snapshot, Function<String, String> text) {
        @Override
        public String toString() {
            final String title = snapshot.title().isBlank() ? text.apply("tab.bookmarks.untitled") : snapshot.title();
            final StringBuilder params = new StringBuilder();
            final List<ParameterId> ids = snapshot.paramIds();
            final int limit = Math.min(ids.size(), 3);
            for (int i = 0; i < limit; i++) {
                if (i > 0) {
                    params.append(", ");
                }
                params.append(ids.get(i).value());
            }
            if (ids.size() > limit) {
                params.append(", ...");
            }
            return MessageFormat.format(
                    text.apply("tab.bookmarks.bookmarkItem"),
                    String.valueOf(snapshot.index() + 1),
                    title,
                    String.valueOf(ids.size()),
                    params.isEmpty() ? text.apply("tab.bookmarks.none") : params.toString());
        }
    }

    static final class ParameterIdRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final String display = value instanceof ParameterId paramId ? paramId.value() : String.valueOf(value);
            return super.getListCellRendererComponent(list, display, index, isSelected, cellHasFocus);
        }
    }

    static final class ConflictPolicyRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;
        private final transient Function<String, String> text;

        ConflictPolicyRenderer(final Function<String, String> text) {
            this.text = Objects.requireNonNull(text, "text");
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<?> list,
                final Object value,
                final int index,
                final boolean isSelected,
                final boolean cellHasFocus) {
            final String display = value instanceof ParameterBookmarkConflictPolicy policy
                    ? CurveDisplayNames.bookmarkConflictPolicyName(policy, text)
                    : String.valueOf(value);
            return super.getListCellRendererComponent(list, display, index, isSelected, cellHasFocus);
        }
    }
}
