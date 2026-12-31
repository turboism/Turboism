package dev.turboism.plugin.historypanel.service;

import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Formats semantic {@link HistoryEntryDetail} projections into inline and plain row labels. */
final class HistoryRowPresentationFormatter {

    private static final String PROPERTY_VERTEX_POSITIONS = "vertexPositions";
    private static final String PROPERTY_CONTROL_POINT_POSITIONS = "controlPointPositions";
    private static final String PROPERTY_VERTEX_SELECTION = "vertexSelection";
    private static final String PROPERTY_OBJECT_SELECTION = "selection";
    private static final String PROPERTY_TRANSLATION = "translation";
    private static final String PROPERTY_KEYFORM_POSITIONS_BATCH = "keyformPositionsBatch";
    private static final HistoryVocabulary VOCABULARY = HistoryVocabulary.standard();
    private static final String CONTROL_POINT_EDIT_KEY = "history.entry.action.control-point-move";
    private static final String WARP_KEYFORM_POSITIONS_OPERATION = "cubism.warp-deformer.keyforms.set-positions";
    private static final String LABEL_SEPARATOR = " · ";
    private static final String WORD_SPACE = " ";
    private static final String TARGET_NAME_SEPARATOR = ", ";
    private static final String DEFORMER_TYPE = "DEFORMER";
    private static final String ART_MESH_TYPE = "ART_MESH";
    private static final String WARP_DEFORMER_TYPE = "WARP_DEFORMER";
    private static final String ROTATION_DEFORMER_TYPE = "ROTATION_DEFORMER";
    private static final int MAX_GROUP_TRAVERSAL_DEPTH = 8;
    private static final int MAX_VALUE_TOKEN_DEPTH = 4;

    private final PluginLocalization localization;
    private final HistoryRelationLabelFormatter relationLabelFormatter;

    HistoryRowPresentationFormatter(final PluginLocalization localization) {
        this.localization = Objects.requireNonNull(localization, "localization");
        this.relationLabelFormatter = new HistoryRelationLabelFormatter(this.localization);
    }

    record RowPresentation(Optional<UiInlineLabel> inlineLabel, String plainLabel) {}

    RowPresentation format(final HistoryEntryDetail semantic, final String unavailable) {
        final Optional<UiInlineLabel> richLabel = richInlineLabel(semantic, unavailable)
                .or(() -> promotedChildLabel(semantic, unavailable))
                .or(() -> groupedInlineLabel(semantic, unavailable));
        if (richLabel.isPresent()) {
            return new RowPresentation(richLabel, richLabel.orElseThrow().fallbackText());
        }
        final List<HistoryTarget> targets = collectUniqueTargets(semantic);
        final boolean controlPoints = isKnownWarpControlEdit(semantic.origin())
                || collectGroupedChanges(semantic)
                        .filter(changes ->
                                changes.stream().allMatch(change -> isControlPointChange(change.change(), targets)))
                        .isPresent();
        final String subject = controlPoints ? deformerNames(targets) : targetNames(targets);
        final String headline = (controlPoints
                        ? localization.text(CONTROL_POINT_EDIT_KEY)
                        : detailHeadline(semantic, targets.size(), !subject.isEmpty()))
                + unavailable;
        final Optional<IconSpec> icon = commonIcon(semantic.origin(), targets);
        final Optional<UiInlineLabel> fallbackLabel = subjectActionLabel(icon, subject, headline);
        if (fallbackLabel.isPresent()) {
            return new RowPresentation(
                    fallbackLabel, fallbackLabel.orElseThrow().fallbackText());
        }
        final String plain = subject.isEmpty() ? headline : subject + WORD_SPACE + headline;
        return new RowPresentation(Optional.empty(), plain);
    }

    private Optional<UiInlineLabel> richInlineLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final Optional<UiInlineLabel> meshAction = meshActionLabel(detail, unavailable);
        if (meshAction.isPresent()) {
            return meshAction;
        }
        final HistoryChange change = detail.changes().get(0);
        if (detail.changes().size() != 1
                && !detail.changes().stream()
                        .allMatch(candidate -> candidate.operation() == HistoryChange.Operation.MOVE
                                && candidate
                                        .property()
                                        .filter(PROPERTY_TRANSLATION::equals)
                                        .isPresent()
                                && candidate.targetIndex().equals(change.targetIndex()))) {
            return Optional.empty();
        }
        if (change.relation().isPresent()) {
            return richRelationInlineLabel(detail, change, unavailable);
        }
        if (detail.targets().size() != 1
                || change.targetIndex().filter(index -> index == 0).isEmpty()
                || (change.operation() != HistoryChange.Operation.MOVE
                        && ((change.context().kind() == HistoryEditContext.Kind.UNKNOWN
                                        && detail.group().isEmpty())
                                || isIncompleteKeyformContext(change.context())))) {
            return Optional.empty();
        }
        final HistoryTarget target = detail.targets().get(0);
        final Optional<IconSpec> icon = iconFor(target.type());
        final Optional<String> displayName =
                target.displayName().map(this::localizeValue).filter(name -> !name.isBlank());
        final boolean vertexMove = isVertexMoveChange(change, detail.targets());
        final boolean controlPointMove = isControlPointChange(change, detail.targets());
        final Optional<String> action = vertexMove
                ? Optional.of(localization.text("history.entry.action.vertex-move"))
                : controlPointMove ? Optional.of(localization.text(CONTROL_POINT_EDIT_KEY)) : richAction(change);
        if (displayName.isEmpty()
                || action.isEmpty()
                || (icon.isEmpty() && target(target).isEmpty())) {
            return Optional.empty();
        }

        final Optional<UiInlineLabel> full =
                subjectActionLabel(icon, displayName.orElseThrow(), action.orElseThrow() + unavailable);
        if (full.isPresent()) {
            return full;
        }
        return conciseRichAction(change)
                .flatMap(concise -> subjectActionLabel(icon, displayName.orElseThrow(), concise + unavailable));
    }

    private Optional<UiInlineLabel> meshActionLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.targets().isEmpty()
                || detail.targets().stream().anyMatch(target -> !ART_MESH_TYPE.equals(target.type()))) {
            return Optional.empty();
        }
        final String actionKey;
        if (detail.changes().stream()
                .allMatch(change -> isSetProperty(change, PROPERTY_VERTEX_POSITIONS)
                        || isSetProperty(change, PROPERTY_KEYFORM_POSITIONS_BATCH))) {
            actionKey = "history.entry.action.vertex-move";
        } else if (detail.changes().stream()
                .allMatch(change -> isSetProperty(change, PROPERTY_VERTEX_SELECTION)
                        || isSetProperty(change, PROPERTY_OBJECT_SELECTION))) {
            actionKey = detail.changes().stream().anyMatch(change -> isSetProperty(change, PROPERTY_VERTEX_SELECTION))
                    ? "history.entry.action.vertex-selection"
                    : "history.entry.action.selection";
        } else {
            return Optional.empty();
        }
        final String subject = targetNames(detail.targets());
        return subject.isEmpty()
                ? Optional.empty()
                : subjectActionLabel(iconFor(ART_MESH_TYPE), subject, localization.text(actionKey) + unavailable);
    }

    private static boolean isSetProperty(final HistoryChange change, final String property) {
        return change.operation() == HistoryChange.Operation.SET
                && change.property().filter(property::equals).isPresent();
    }

    /**
     * A host group whose own detail carries no direct change can still prove exactly one
     * child edit (for example a Parts-tree drag the host recorded as one grouped move, or a
     * vertex edit bundled with the host's unmapped selection-undo child). When exactly one
     * untruncated child carries changes, that child headlines the row instead of falling back
     * to the raw host label; unmapped siblings stay represented by the partial metadata.
     */
    private Optional<UiInlineLabel> promotedChildLabel(final HistoryEntryDetail detail, final String unavailable) {
        return singleProvenChild(detail).flatMap(proven -> richInlineLabel(proven, unavailable));
    }

    private static Optional<HistoryEntryDetail> singleProvenChild(final HistoryEntryDetail detail) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || !detail.changes().isEmpty()) {
            return Optional.empty();
        }
        final HistoryGroup group = detail.group().orElse(null);
        if (group == null || group.truncated()) {
            return Optional.empty();
        }
        HistoryEntryDetail proven = null;
        for (final HistoryEntryDetail child : group.children()) {
            if (child.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                    || child.changes().isEmpty()) {
                continue;
            }
            if (proven != null) {
                return Optional.empty();
            }
            proven = child;
        }
        return Optional.ofNullable(proven);
    }

    /** Gives related edits one action so the timeline can retain their shared undo step. */
    private Optional<UiInlineLabel> groupedInlineLabel(final HistoryEntryDetail detail, final String unavailable) {
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                || detail.group().isEmpty()) {
            return Optional.empty();
        }
        final List<HistoryTarget> targets = collectUniqueTargets(detail);
        if (targets.isEmpty()
                || (targets.size() == 1 && !detail.changes().isEmpty())
                || targets.stream()
                        .anyMatch(target -> iconFor(target.type()).isEmpty()
                                && VOCABULARY.target(target.type()).isEmpty())) {
            return Optional.empty();
        }
        final Optional<List<GroupedChange>> collected = collectGroupedChanges(detail);
        if (collected.isEmpty()) {
            return Optional.empty();
        }
        final List<GroupedChange> changes = collected.orElseThrow();
        final Optional<IconSpec> icon = commonIcon(detail.origin(), targets);
        if (changes.stream().allMatch(gc -> isControlPointChange(gc.change(), targets))) {
            return subjectActionLabel(
                    icon, deformerNames(targets), localization.text(CONTROL_POINT_EDIT_KEY) + unavailable);
        }
        final boolean anyRelation =
                changes.stream().anyMatch(gc -> gc.change().relation().isPresent());
        if (anyRelation) {
            if (!changes.stream().allMatch(gc -> gc.change().relation().isPresent())) {
                return Optional.empty();
            }
            return groupedRelationInlineLabel(changes, unavailable);
        }
        final String displayNames = targetNames(targets);
        final String subject = displayNames.isEmpty() ? targetNamesOrIds(targets) : displayNames;
        if (subject.isEmpty()) {
            return Optional.empty();
        }
        if (changes.stream().allMatch(gc -> isVertexMoveChange(gc.change(), targets))) {
            return subjectActionLabel(
                    icon, subject, localization.text("history.entry.action.vertex-move") + unavailable);
        }
        if (changes.stream()
                .allMatch(gc -> isSetProperty(gc.change(), PROPERTY_VERTEX_SELECTION)
                        || isSetProperty(gc.change(), PROPERTY_OBJECT_SELECTION))) {
            final String selectionKey =
                    changes.stream().anyMatch(gc -> isSetProperty(gc.change(), PROPERTY_VERTEX_SELECTION))
                            ? "history.entry.action.vertex-selection"
                            : "history.entry.action.selection";
            return subjectActionLabel(icon, subject, localization.text(selectionKey) + unavailable);
        }
        final HistoryChange first = changes.get(0).change();
        final boolean sameOperationAndProperty = changes.stream()
                .allMatch(gc -> gc.change().operation() == first.operation()
                        && gc.change().property().equals(first.property()));
        if (!sameOperationAndProperty) {
            return Optional.empty();
        }
        final boolean sameValuesAndContext = changes.stream()
                .allMatch(gc -> gc.change().before().equals(first.before())
                        && gc.change().after().equals(first.after())
                        && gc.change().context().equals(first.context()));
        if (sameValuesAndContext) {
            final Optional<String> action = richAction(first);
            if (action.isEmpty()) {
                return Optional.empty();
            }
            final Optional<UiInlineLabel> full = subjectActionLabel(icon, subject, action.orElseThrow() + unavailable);
            if (full.isPresent()) {
                return full;
            }
        }
        return conciseRichAction(first).flatMap(concise -> subjectActionLabel(icon, subject, concise + unavailable));
    }

    private record GroupedChange(HistoryEntryDetail owner, HistoryChange change) {}

    static List<HistoryTarget> collectUniqueTargets(final HistoryEntryDetail detail) {
        final List<HistoryTarget> result = new ArrayList<>();
        collectTargetsInto(detail, result, 0);
        return result;
    }

    private static void collectTargetsInto(
            final HistoryEntryDetail detail, final List<HistoryTarget> accumulator, final int depth) {
        if (depth > MAX_GROUP_TRAVERSAL_DEPTH) {
            return;
        }
        for (final HistoryTarget target : detail.targets()) {
            if (!accumulator.contains(target)) {
                accumulator.add(target);
            }
        }
        detail.group().ifPresent(group -> {
            for (final HistoryEntryDetail child : group.children()) {
                collectTargetsInto(child, accumulator, depth + 1);
            }
        });
    }

    private static Optional<List<GroupedChange>> collectGroupedChanges(final HistoryEntryDetail detail) {
        final List<GroupedChange> accumulator = new ArrayList<>();
        if (!collectGroupedChangesInto(detail, accumulator, 0) || accumulator.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(accumulator);
    }

    private static boolean collectGroupedChangesInto(
            final HistoryEntryDetail detail, final List<GroupedChange> accumulator, final int depth) {
        if (depth > MAX_GROUP_TRAVERSAL_DEPTH) {
            return false;
        }
        if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            return true;
        }
        final Optional<HistoryGroup> group = detail.group();
        if (group.isPresent()) {
            final HistoryGroup historyGroup = group.orElseThrow();
            if (historyGroup.truncated()) {
                return false;
            }
            if (!historyGroup.children().isEmpty() && depth == MAX_GROUP_TRAVERSAL_DEPTH) {
                return false;
            }
            final int beforeSize = accumulator.size();
            for (final HistoryEntryDetail child : historyGroup.children()) {
                if (!collectGroupedChangesInto(child, accumulator, depth + 1)) {
                    return false;
                }
            }
            if (accumulator.size() == beforeSize) {
                for (final HistoryChange change : detail.changes()) {
                    accumulator.add(new GroupedChange(detail, change));
                }
            }
            return true;
        }
        for (final HistoryChange change : detail.changes()) {
            accumulator.add(new GroupedChange(detail, change));
        }
        return true;
    }

    private Optional<UiInlineLabel> groupedRelationInlineLabel(
            final List<GroupedChange> changes, final String unavailable) {
        final List<HistoryRelationLabelFormatter.RelationEntry> entries = new ArrayList<>(changes.size());
        for (final GroupedChange groupedChange : changes) {
            final HistoryChange change = groupedChange.change();
            final Optional<Integer> targetIndex = change.targetIndex();
            final List<HistoryTarget> ownerTargets = groupedChange.owner().targets();
            if (targetIndex.isEmpty() || targetIndex.orElseThrow() >= ownerTargets.size()) {
                return Optional.empty();
            }
            final Optional<HistoryRelationChange> relation = change.relation();
            if (relation.isEmpty()) {
                return Optional.empty();
            }
            entries.add(new HistoryRelationLabelFormatter.RelationEntry(
                    relation.orElseThrow(), ownerTargets.get(targetIndex.orElseThrow())));
        }
        return relationLabelFormatter
                .formatGroup(entries)
                .flatMap(label -> appendUnavailableSuffix(label, unavailable));
    }

    private Optional<UiInlineLabel> richRelationInlineLabel(
            final HistoryEntryDetail detail, final HistoryChange change, final String unavailable) {
        final Optional<Integer> targetIndex = change.targetIndex();
        if (targetIndex.isEmpty()
                || targetIndex.orElseThrow() >= detail.targets().size()) {
            return Optional.empty();
        }
        final Optional<HistoryRelationChange> relation = change.relation();
        if (relation.isEmpty()) {
            return Optional.empty();
        }
        return relationLabelFormatter
                .format(relation.orElseThrow(), detail.targets().get(targetIndex.orElseThrow()))
                .flatMap(label -> appendUnavailableSuffix(label, unavailable));
    }

    private static Optional<UiInlineLabel> appendUnavailableSuffix(
            final UiInlineLabel label, final String unavailable) {
        if (unavailable.isEmpty()) {
            return Optional.of(label);
        }
        if (label.fallbackText().length() > UiInlineLabel.MAX_TOTAL_TEXT_LENGTH - unavailable.length()) {
            return Optional.empty();
        }
        final List<UiInlineLabel.Run> runs = new ArrayList<>(label.runs());
        appendBoundedTextRuns(runs, unavailable);
        return runs.size() <= UiInlineLabel.MAX_RUNS ? Optional.of(UiInlineLabel.of(runs)) : Optional.empty();
    }

    static void appendBoundedTextRuns(final List<UiInlineLabel.Run> runs, final String text) {
        int start = 0;
        while (start < text.length()) {
            int end = Math.min(start + UiInlineLabel.MAX_RUN_TEXT_LENGTH, text.length());
            if (end < text.length()
                    && Character.isHighSurrogate(text.charAt(end - 1))
                    && Character.isLowSurrogate(text.charAt(end))) {
                end--;
            }
            if (end == start) {
                end = text.offsetByCodePoints(start, 1);
            }
            runs.add(UiInlineLabel.textRun(text.substring(start, end)));
            start = end;
        }
    }

    private Optional<String> richAction(final HistoryChange change) {
        return switch (change.operation()) {
            case SET ->
                change.property().flatMap(this::property).map(property -> formatRichSetAction(property, change));
            case ADD ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(appendActionContext(localization.text("history.entry.action.add"), change))
                        : Optional.empty();
            case REMOVE ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(appendActionContext(localization.text("history.entry.action.remove"), change))
                        : Optional.empty();
            case MOVE -> Optional.of(appendActionContext(localization.text("history.entry.action.move"), change));
            case UNKNOWN -> Optional.empty();
        };
    }

    private Optional<String> conciseRichAction(final HistoryChange change) {
        return switch (change.operation()) {
            case SET ->
                change.property()
                        .flatMap(this::property)
                        .map(property -> localization.format("history.entry.action.set", property));
            case ADD ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(localization.text("history.entry.action.add"))
                        : Optional.empty();
            case REMOVE ->
                change.property().isEmpty()
                                || change.property().flatMap(this::property).isPresent()
                        ? Optional.of(localization.text("history.entry.action.remove"))
                        : Optional.empty();
            case MOVE -> Optional.of(localization.text("history.entry.action.move"));
            case UNKNOWN -> Optional.empty();
        };
    }

    private String formatRichSetAction(final String property, final HistoryChange change) {
        final Optional<String> before = nonBlankLocalizedValue(change.before());
        final Optional<String> after = nonBlankLocalizedValue(change.after());
        final String base;
        if (before.isPresent() && after.isPresent()) {
            base = localization.format(
                    "history.entry.action.set-range", property, before.orElseThrow(), after.orElseThrow());
        } else if (after.isPresent()) {
            base = localization.format("history.entry.action.set-after", property, after.orElseThrow());
        } else if (before.isPresent()) {
            base = localization.format("history.entry.action.set-before", property, before.orElseThrow());
        } else {
            base = localization.format("history.entry.action.set", property);
        }
        return appendActionContext(base, change);
    }

    private String appendActionContext(final String base, final HistoryChange change) {
        return actionContext(change.context())
                .map(ctx -> localization.format("history.entry.action.with-context", base, ctx))
                .orElse(base);
    }

    private Optional<String> nonBlankLocalizedValue(final Optional<String> raw) {
        return raw.filter(value -> !value.isBlank()).map(this::localizeValue).filter(localized -> !localized.isBlank());
    }

    private Optional<String> actionContext(final HistoryEditContext context) {
        return switch (context.kind()) {
            case OBJECT, DOCUMENT, UNKNOWN -> Optional.empty();
            case DEFAULT_FORM -> Optional.of(localization.text("history.entry.action.context.default-form"));
            case KEYFORM, MORPH_KEYFORM ->
                formattedKeyformCoordinates(context)
                        .map(joined -> localization.format("history.entry.action.context.keyform", joined));
        };
    }

    private Optional<String> formattedKeyformCoordinates(final HistoryEditContext context) {
        if (context.coordinates().isEmpty()) {
            return Optional.empty();
        }
        final List<String> coordinates = new ArrayList<>();
        for (final var coordinate : context.coordinates()) {
            final Optional<String> parameter =
                    coordinate.parameter().displayName().or(coordinate.parameter()::id);
            if (parameter.isEmpty()) {
                return Optional.empty();
            }
            coordinates.add(localization.format(
                    "history.entry.context.coordinate", parameter.orElseThrow(), coordinate.value()));
        }
        return Optional.of(String.join(", ", coordinates));
    }

    private String localizeValue(final String raw) {
        return localizeValue(raw, 0);
    }

    private String localizeValue(final String raw, final int depth) {
        if (raw == null || raw.isEmpty() || depth >= MAX_VALUE_TOKEN_DEPTH) {
            return raw == null ? "" : raw;
        }
        final Optional<HistoryVocabulary.ParsedValueToken> parsed = VOCABULARY.parseValueToken(raw);
        if (parsed.isEmpty()) {
            return raw;
        }
        final HistoryVocabulary.ParsedValueToken token = parsed.orElseThrow();
        final List<String> rawArgs = token.arguments();
        final String[] localizedArgs = new String[rawArgs.size()];
        for (int i = 0; i < rawArgs.size(); i++) {
            localizedArgs[i] = localizeValue(rawArgs.get(i), depth + 1);
        }
        if (token.entry().arity() == -1) {
            final String separator = localization.text(token.entry().i18nKey());
            return String.join(separator, localizedArgs);
        }
        if (localizedArgs.length == 0) {
            return localization.text(token.entry().i18nKey());
        }
        return localization.format(token.entry().i18nKey(), (Object[]) localizedArgs);
    }

    private static Optional<IconSpec> iconFor(final String type) {
        return switch (type) {
            case ART_MESH_TYPE -> Optional.of(new IconSpec(CubismIcon.ART_MESH, "history.icon.art-mesh"));
            case WARP_DEFORMER_TYPE ->
                Optional.of(new IconSpec(CubismIcon.WARP_DEFORMER, "history.icon.warp-deformer"));
            case ROTATION_DEFORMER_TYPE ->
                Optional.of(new IconSpec(CubismIcon.ROTATION_DEFORMER, "history.icon.rotation-deformer"));
            case "PART" -> Optional.of(new IconSpec(CubismIcon.PART, "history.icon.part"));
            default -> Optional.empty();
        };
    }

    private record IconSpec(CubismIcon icon, String fallbackKey) {}

    /** Uses a common geometry icon when the history proves one object type. */
    private static Optional<IconSpec> commonIcon(final HistoryOrigin origin, final List<HistoryTarget> targets) {
        if (targets.isEmpty()) {
            return isKnownWarpControlEdit(origin) ? iconFor(WARP_DEFORMER_TYPE) : Optional.empty();
        }
        final String type = targets.get(0).type();
        return targets.stream().allMatch(target -> type.equals(target.type())) ? iconFor(type) : Optional.empty();
    }

    private Optional<UiInlineLabel> subjectActionLabel(
            final Optional<IconSpec> icon, final String subject, final String headline) {
        if (icon.isEmpty() && subject.isEmpty()) {
            return Optional.empty();
        }
        final String iconName =
                icon.map(spec -> localization.text(spec.fallbackKey())).orElse("");
        final int iconLength = icon.isPresent() ? iconName.length() + WORD_SPACE.length() : 0;
        final int subjectLength = subject.isEmpty() ? 0 : subject.length() + WORD_SPACE.length();
        if (iconLength + subjectLength + headline.length() > UiInlineLabel.MAX_TOTAL_TEXT_LENGTH) {
            return Optional.empty();
        }
        final List<UiInlineLabel.Run> runs = new ArrayList<>();
        icon.ifPresent(spec -> {
            runs.add(UiInlineLabel.iconRun(new UiIconRef(spec.icon()), iconName));
            runs.add(UiInlineLabel.textRun(WORD_SPACE));
        });
        if (!subject.isEmpty()) {
            appendObjectName(runs, subject);
            runs.add(UiInlineLabel.textRun(WORD_SPACE));
        }
        appendBoundedTextRuns(runs, headline);
        return runs.size() <= UiInlineLabel.MAX_RUNS ? Optional.of(UiInlineLabel.of(runs)) : Optional.empty();
    }

    /** Delimits a literal name span for the native history renderer. */
    static void appendObjectName(final List<UiInlineLabel.Run> runs, final String name) {
        runs.add(UiInlineLabel.textRun(""));
        appendBoundedTextRuns(runs, name);
        runs.add(UiInlineLabel.textRun(""));
    }

    private String detailHeadline(final HistoryEntryDetail detail, final int affected, final boolean named) {
        final boolean labelOnly = detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY;
        // A group detail only carries root changes when the decoder hoisted a proven
        // single-subject or single-child edit; an unhoisted group with exactly one proven
        // child still formats that child's structured change instead of falling back to
        // a generic grouped-edit label when the target has no displayName.
        final HistoryEntryDetail effective =
                detail.changes().isEmpty() ? singleProvenChild(detail).orElse(detail) : detail;
        final boolean hoisted =
                effective.group().isEmpty() || effective.changes().size() == 1;
        final Optional<String> semanticChange;
        if (labelOnly || !hoisted) {
            semanticChange = Optional.empty();
        } else if (named) {
            final boolean singleChange = effective.changes().size() == 1;
            semanticChange = effective.changes().stream()
                    .map(change -> namedSemanticAction(effective, change, singleChange))
                    .flatMap(Optional::stream)
                    .findFirst();
        } else {
            semanticChange = effective.changes().stream()
                    .map(change -> change(effective, change))
                    .flatMap(Optional::stream)
                    .findFirst();
        }
        final StringBuilder result = new StringBuilder(semanticChange.orElseGet(() -> fallbackHeadline(detail)));
        if (detail.detailLevel() != HistoryAction.DetailLevel.PARTIAL) {
            result.append(LABEL_SEPARATOR)
                    .append(localization.text(
                            "history.entry.level." + detail.detailLevel().name().toLowerCase(Locale.ROOT)));
        }
        if (!named) {
            result.append(LABEL_SEPARATOR).append(localization.format("history.entry.affected", affected));
        }
        if (semanticChange.isPresent() && effective.changes().size() > 1) {
            result.append(" +").append(effective.changes().size() - 1);
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            result.append(LABEL_SEPARATOR).append(localization.text("history.entry.no-detail"));
        }
        return result.toString();
    }

    String fallbackHeadline(final HistoryEntryDetail detail) {
        final String code = detail.degradationCode().orElse("");
        final boolean grouped = detail.group().isPresent();
        final boolean truncated = detail.group().map(HistoryGroup::truncated).orElse(false);
        final Optional<HistoryVocabulary.DegradationEntry> entry = VOCABULARY.degradation(code);
        if (entry.isPresent()) {
            final HistoryVocabulary.DegradationEntry degradation = entry.orElseThrow();
            if (degradation.preferDomainTarget()) {
                final String domainName = detail.targets().stream()
                        .map(HistoryTarget::type)
                        .filter(type -> type.startsWith("SWING."))
                        .map(VOCABULARY::target)
                        .flatMap(Optional::stream)
                        .map(targetEntry -> localization.text(targetEntry.i18nKey()))
                        .findFirst()
                        .orElseGet(() -> localization.text("history.target.swing.unknown"));
                return localization.format(degradation.i18nKey(), domainName);
            }
            final HistoryVocabulary.GroupFallbackBehavior groupBehavior = degradation.groupBehavior();
            final String key =
                    switch (groupBehavior) {
                        case GROUP_OR_TRUNCATED ->
                            truncated ? "history.entry.fallback.group-truncated" : degradation.i18nKey();
                        case GROUP_IF_GROUPED ->
                            grouped
                                    ? (truncated
                                            ? "history.entry.fallback.group-truncated"
                                            : "history.entry.fallback.group")
                                    : degradation.i18nKey();
                        case NONE -> degradation.i18nKey();
                    };
            return localization.text(key);
        }
        final String key;
        if (grouped) {
            key = truncated ? "history.entry.fallback.group-truncated" : "history.entry.fallback.group";
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.PARTIAL) {
            key = "history.entry.fallback.partial";
        } else if (detail.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY) {
            key = "history.entry.fallback.unmapped";
        } else {
            key = "history.entry.fallback.edit";
        }
        return localization.text(key);
    }

    private static boolean isDeformer(final HistoryTarget target) {
        return switch (target.type()) {
            case DEFORMER_TYPE, WARP_DEFORMER_TYPE, ROTATION_DEFORMER_TYPE -> true;
            default -> false;
        };
    }

    private String deformerNames(final List<HistoryTarget> targets) {
        return targetNames(targets.stream()
                .filter(HistoryRowPresentationFormatter::isDeformer)
                .toList());
    }

    private String targetNames(final List<HistoryTarget> targets) {
        return targets.stream()
                .map(HistoryTarget::displayName)
                .flatMap(Optional::stream)
                .map(this::localizeValue)
                .filter(name -> !name.isBlank())
                .collect(java.util.stream.Collectors.joining(TARGET_NAME_SEPARATOR));
    }

    private String targetNamesOrIds(final List<HistoryTarget> targets) {
        return targets.stream()
                .map(target -> target.displayName().or(target::id))
                .flatMap(Optional::stream)
                .filter(name -> !name.isBlank())
                .map(this::localizeValue)
                .collect(java.util.stream.Collectors.joining(TARGET_NAME_SEPARATOR));
    }

    private Optional<String> namedSemanticAction(
            final HistoryEntryDetail detail, final HistoryChange change, final boolean detailed) {
        final Optional<HistoryTarget> target = change.targetIndex()
                .filter(index -> index < detail.targets().size())
                .map(detail.targets()::get)
                .or(() -> detail.targets().isEmpty()
                        ? Optional.empty()
                        : Optional.of(detail.targets().get(0)));
        if (target.isEmpty() || VOCABULARY.target(target.orElseThrow().type()).isEmpty()) {
            return Optional.empty();
        }
        if (change.operation() != HistoryChange.Operation.MOVE
                && ((change.context().kind() == HistoryEditContext.Kind.UNKNOWN
                                && detail.group().isEmpty())
                        || isIncompleteKeyformContext(change.context()))) {
            return Optional.empty();
        }
        if (isVertexMoveChange(change, detail.targets())) {
            return Optional.of(localization.text("history.entry.action.vertex-move"));
        }
        if (isControlPointChange(change, detail.targets())) {
            return Optional.of(localization.text(CONTROL_POINT_EDIT_KEY));
        }
        return detailed ? richAction(change) : conciseRichAction(change);
    }

    private static boolean isIncompleteKeyformContext(final HistoryEditContext context) {
        return (context.kind() == HistoryEditContext.Kind.KEYFORM
                        || context.kind() == HistoryEditContext.Kind.MORPH_KEYFORM)
                && context.coordinates().isEmpty();
    }

    private static boolean isVertexMoveChange(final HistoryChange change, final List<HistoryTarget> targets) {
        return isSetProperty(change, PROPERTY_VERTEX_POSITIONS)
                || (isSetProperty(change, PROPERTY_KEYFORM_POSITIONS_BATCH)
                        && !targets.isEmpty()
                        && targets.stream().allMatch(target -> ART_MESH_TYPE.equals(target.type())));
    }

    private static boolean isControlPointChange(final HistoryChange change, final List<HistoryTarget> targets) {
        return change.operation() == HistoryChange.Operation.SET
                && change.property()
                        .filter(property -> PROPERTY_CONTROL_POINT_POSITIONS.equals(property)
                                || PROPERTY_KEYFORM_POSITIONS_BATCH.equals(property)
                                        && !targets.isEmpty()
                                        && targets.stream()
                                                .allMatch(target -> WARP_DEFORMER_TYPE.equals(target.type())))
                        .isPresent();
    }

    private static boolean isKnownWarpControlEdit(final HistoryOrigin origin) {
        return origin.kind() == HistoryOrigin.Kind.TURBOISM
                && origin.operationId()
                        .filter(WARP_KEYFORM_POSITIONS_OPERATION::equals)
                        .isPresent();
    }

    private Optional<String> change(final HistoryEntryDetail detail, final HistoryChange change) {
        final Optional<HistoryTarget> target = change.targetIndex()
                .filter(index -> index < detail.targets().size())
                .map(detail.targets()::get);
        if (target.isEmpty()) {
            return Optional.empty();
        }
        final Optional<String> targetText = target(target.orElseThrow());
        final Optional<String> contextText = context(change.context());
        if (targetText.isEmpty() || contextText.isEmpty()) {
            return Optional.empty();
        }
        if (change.operation() == HistoryChange.Operation.SET) {
            final Optional<String> propertyText = change.property().flatMap(this::property);
            if (propertyText.isEmpty()) {
                return Optional.empty();
            }
            final Optional<String> before = nonBlankLocalizedValue(change.before());
            final Optional<String> after = nonBlankLocalizedValue(change.after());
            if (before.isPresent() && after.isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        before.orElseThrow(),
                        after.orElseThrow()));
            }
            if (after.isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set-after",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        after.orElseThrow()));
            }
            if (before.isPresent()) {
                return Optional.of(localization.format(
                        "history.entry.change.set-before",
                        targetText.orElseThrow(),
                        contextText.orElseThrow(),
                        propertyText.orElseThrow(),
                        before.orElseThrow()));
            }
            return Optional.of(localization.format(
                    "history.entry.change.set-property",
                    targetText.orElseThrow(),
                    contextText.orElseThrow(),
                    propertyText.orElseThrow()));
        }
        if (change.operation() == HistoryChange.Operation.ADD) {
            return Optional.of(localization.format(
                    "history.entry.change.add", targetText.orElseThrow(), contextText.orElseThrow()));
        }
        if (change.operation() == HistoryChange.Operation.REMOVE) {
            return Optional.of(localization.format(
                    "history.entry.change.remove", targetText.orElseThrow(), contextText.orElseThrow()));
        }
        if (change.operation() == HistoryChange.Operation.MOVE) {
            final Optional<String> before = nonBlankLocalizedValue(change.before());
            final Optional<String> after = nonBlankLocalizedValue(change.after());
            final String amount;
            if (before.isPresent() && after.isPresent()) {
                amount = " " + before.orElseThrow() + "→" + after.orElseThrow();
            } else {
                amount = after.map(value -> " " + value).orElse("");
            }
            return Optional.of(localization.format(
                    "history.entry.change.move", targetText.orElseThrow(), contextText.orElseThrow(), amount));
        }
        return Optional.empty();
    }

    private Optional<String> context(final HistoryEditContext context) {
        return switch (context.kind()) {
            case OBJECT, DOCUMENT -> Optional.of("");
            case DEFAULT_FORM -> Optional.of(localization.text("history.entry.context.default-form"));
            case KEYFORM, MORPH_KEYFORM ->
                formattedKeyformCoordinates(context)
                        .map(joined -> localization.format("history.entry.context.keyform", joined));
            case UNKNOWN -> Optional.empty();
        };
    }

    Optional<String> property(final String property) {
        return VOCABULARY
                .property(property)
                .map(HistoryVocabulary.PropertyEntry::i18nKey)
                .map(localization::text);
    }

    Optional<String> target(final HistoryTarget target) {
        final Optional<HistoryVocabulary.TargetEntry> entry = VOCABULARY.target(target.type());
        if (entry.isEmpty()) {
            return Optional.empty();
        }
        final String type = localization.text(entry.orElseThrow().i18nKey());
        return Optional.of(target.displayName()
                .or(target::id)
                .map(this::localizeValue)
                .map(name -> localization.format("history.entry.target.named", type, name))
                .orElse(type));
    }
}
