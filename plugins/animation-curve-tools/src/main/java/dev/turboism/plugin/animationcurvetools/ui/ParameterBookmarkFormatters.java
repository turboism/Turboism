package dev.turboism.plugin.animationcurvetools.ui;

import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkConflictPolicy;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyResult;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkCopyTarget;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSceneSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkSnapshot;
import dev.turboism.sdk.cubism.animation.AnimationParameterBookmarkService.ParameterBookmarkTrackSnapshot;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import java.awt.Component;
import java.text.MessageFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JList;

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
