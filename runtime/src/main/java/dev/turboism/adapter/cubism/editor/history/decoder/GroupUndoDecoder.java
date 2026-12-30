package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.SimpleUndoWriterTargetResolver;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** Bounded decoder for the exact verified {@code GroupUndo} class. */
final class GroupUndoDecoder implements NativeHistoryDecoder {

    private static final int MAX_GROUP_CHILDREN = 64;

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        final Object rawChildren = handles.group().groupEdits().invoke(entry);
        final Object rawCount = handles.group().groupCount().invoke(entry);
        if (!(rawChildren instanceof List<?> nativeChildren) || !(rawCount instanceof Integer count)) {
            return NativeHistoryDecodeResult.failed("history.detail.group-shape-invalid");
        }
        final ArrayList<HistoryEntryDetail> children = new ArrayList<>();
        boolean truncated = count != nativeChildren.size();
        final int projectedCount = Math.min(nativeChildren.size(), MAX_GROUP_CHILDREN);
        withholdEarlierWriters(resolver, handles, entry, nativeChildren, projectedCount, depth, count, context);
        int noChangeCount = 0;
        int selectionOnlyCount = 0;
        for (int index = 0; index < projectedCount; index++) {
            final Object child = nativeChildren.get(index);
            final String childLabel = childLabel(handles, child, context);
            final NativeHistoryDecodeResult result = registry.decode(child, childLabel, context, depth + 1);
            if (result.outcome() == NativeHistoryDecodeResult.Outcome.NO_CHANGE) {
                noChangeCount++;
                if (SelectionUndoDecoder.SELECTION_ONLY_DIAGNOSTIC.equals(result.diagnosticId())) {
                    selectionOnlyCount++;
                }
                continue;
            }
            final HistoryEntryDetail detail = result.detail()
                    .orElseGet(() -> HistoryEntryDetail.labelOnly(
                            childLabel, HistoryOrigin.hostUnattributed(), result.diagnosticId()));
            children.add(detail);
            if (result.diagnosticId().contains("limit")
                    || detail.group().map(HistoryGroup::truncated).orElse(false)) {
                truncated = true;
            }
        }
        if (nativeChildren.size() > projectedCount) truncated = true;
        if (!truncated && children.isEmpty() && noChangeCount > 0) {
            if (selectionOnlyCount == noChangeCount) {
                return NativeHistoryDecodeResult.decoded(SelectionUndoDecoder.buildSelectionDetail(
                        resolver, entry, context.boundedLabel(label), Optional.empty()));
            }
            return NativeHistoryDecodeResult.noChange("history.detail.group-no-change");
        }
        if (!truncated) {
            final Optional<HistoryEntryDetail> coalesced =
                    PartMembershipRelations.coalesce(children, context.boundedLabel(label));
            if (coalesced.isPresent()) {
                return NativeHistoryDecodeResult.decoded(coalesced.orElseThrow());
            }
        }
        final boolean full = !truncated
                && !children.isEmpty()
                && children.stream().allMatch(child -> child.detailLevel() == HistoryAction.DetailLevel.FULL);
        final int nativeGroupCount = Math.max(count, nativeChildren.size());
        final int observedChildCount =
                !truncated && noChangeCount > 0 ? children.size() : Math.max(nativeGroupCount, children.size());
        final Optional<HistoryGroup> group =
                Optional.of(new HistoryGroup(Optional.empty(), observedChildCount, children, truncated));
        // A group whose every child proves the same change on the same object is one operator
        // action: the subject is hoisted so the row can name it, while the bounded children stay
        // attached for audit.
        if (!truncated) {
            final Optional<HistoryEntryDetail> hoisted =
                    hoistUniformSubject(children, context.boundedLabel(label), group);
            if (hoisted.isPresent()) {
                return NativeHistoryDecodeResult.decoded(hoisted.orElseThrow(), OptionalInt.of(nativeGroupCount));
            }
        }
        final HistoryEntryDetail detail = new HistoryEntryDetail(
                context.boundedLabel(label),
                full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                group,
                full
                        ? Optional.empty()
                        : Optional.of(truncated ? "history.detail.group-truncated" : "history.detail.group-partial"));
        return NativeHistoryDecodeResult.decoded(detail, OptionalInt.of(nativeGroupCount));
    }

    /**
     * Projects a provably single-subject group as that subject plus the one change every child
     * agrees on.
     *
     * <p>A canvas drag commits one snapshot child per keyform of the same object. Hoisting is only
     * allowed when every projected child names the same target with the same kind of change —
     * a group containing a label-only, multi-change, or different-subject child describes more
     * than one fact and stays a plain group row.</p>
     */
    private static Optional<HistoryEntryDetail> hoistUniformSubject(
            final List<HistoryEntryDetail> children, final String label, final Optional<HistoryGroup> group) {
        if (children.isEmpty()) return Optional.empty();
        HistoryTarget subject = null;
        HistoryChange.Operation operation = null;
        String property = null;
        HistoryEditContext context = null;
        Optional<String> before = null;
        Optional<String> after = null;
        boolean uniformContext = true;
        boolean uniformValues = true;
        boolean full = true;
        for (final HistoryEntryDetail child : children) {
            if (child.detailLevel() == HistoryAction.DetailLevel.LABEL_ONLY
                    || child.targets().size() != 1
                    || child.changes().size() != 1) {
                return Optional.empty();
            }
            final HistoryTarget childTarget = child.targets().get(0);
            final HistoryChange childChange = child.changes().get(0);
            if (childChange.relation().isPresent()) return Optional.empty();
            if (subject == null) {
                subject = childTarget;
                operation = childChange.operation();
                property = childChange.property().orElse(null);
                context = childChange.context();
                before = childChange.before();
                after = childChange.after();
            } else {
                if (!subject.equals(childTarget)
                        || operation != childChange.operation()
                        || !java.util.Objects.equals(
                                property, childChange.property().orElse(null))) {
                    return Optional.empty();
                }
                uniformContext = uniformContext && context.equals(childChange.context());
                uniformValues =
                        uniformValues && before.equals(childChange.before()) && after.equals(childChange.after());
            }
            full = full && child.detailLevel() == HistoryAction.DetailLevel.FULL;
        }
        final HistoryEditContext projectedContext = uniformContext
                ? context
                : new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of());
        // When children agree on subject, operation and property but not on values, the hoisted
        // row still names what was done to what — it is PARTIAL because the single projected
        // change cannot carry one honest before/after pair.
        // A scope-varying form-sensitive group is also PARTIAL: it cannot be recast as an OBJECT
        // change just because its children share one target.
        final boolean complete = full && uniformContext && uniformValues;
        return Optional.of(new HistoryEntryDetail(
                label,
                complete ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(subject),
                List.of(new HistoryChange(
                        operation,
                        Optional.of(0),
                        Optional.ofNullable(property),
                        uniformValues ? before : Optional.empty(),
                        uniformValues ? after : Optional.empty(),
                        projectedContext)),
                group,
                complete
                        ? Optional.empty()
                        : Optional.of(
                                !uniformContext
                                        ? "history.detail.group-scope-vary"
                                        : uniformValues
                                                ? "history.detail.group-partial"
                                                : "history.detail.group-values-vary")));
    }

    /**
     * Withholds live-target reads from writers that are not proven to be the last writer of their
     * object in the complete bounded group graph.
     *
     * <p>A group may write the same object more than once, and the live target then holds the
     * <em>last</em> writer's result. Reading it for an earlier child would report that child's post
     * state as a later one's, so only the last writer of each object may use it. The scan follows
     * exact nested GroupUndo and SimpleUndo selectors in child order; identity is the live object
     * itself, which is exactly what the read would use.</p>
     *
     * <p>If the bounded graph is truncated, cyclic, over budget, or contains an unknown/unreadable
     * node, every discovered SimpleUndo is withheld because the scan cannot prove that it has no
     * later writer. Nothing is withheld when the Simple family is not authorised: its children
     * decode as unsupported either way, so there is nothing to protect.</p>
     */
    private static void withholdEarlierWriters(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object root,
            final List<?> nativeChildren,
            final int projectedCount,
            final int depth,
            final int count,
            final NativeHistoryDecodeContext context) {
        final boolean propertyAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.PROPERTY_REQUIRED_ALIASES);
        final boolean simpleAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.SIMPLE_REQUIRED_ALIASES);
        final boolean listAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.LIST_REQUIRED_ALIASES);
        final boolean keyformGridAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.KEYFORM_GRID_REQUIRED_ALIASES);
        final boolean formAnimationAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_REQUIRED_ALIASES);
        final boolean formAnimationAllAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.FORM_ANIMATION_ALL_REQUIRED_ALIASES);
        if (!propertyAuthorized
                && !simpleAuthorized
                && !listAuthorized
                && !keyformGridAuthorized
                && !formAnimationAuthorized
                && !formAnimationAllAuthorized) {
            return;
        }

        final WriterScan scan = new WriterScan(
                resolver,
                handles,
                propertyAuthorized,
                simpleAuthorized,
                listAuthorized,
                keyformGridAuthorized,
                formAnimationAuthorized,
                formAnimationAllAuthorized);
        scan.root(root, nativeChildren, projectedCount, depth, count);
        if (!scan.complete()) {
            // A bounded scan that cannot prove the complete writer order must not allow any
            // discovered SimpleUndo, ListUndo, KeyFormGridUndo, or FormAnimationUndo* to read live state: an unseen
            // writer may be later in the truncated or unknown portion of the graph.
            for (final Object writerEntry : scan.writerEntries()) {
                context.withholdLivePostState(writerEntry);
            }
            return;
        }
        for (final WriterScan.Writer writer : scan.writers()) {
            // An unreadable-but-positioned node (for example the host's selection undo child)
            // only threatens writers visited before it: writes execute in child order, so
            // an earlier-positioned node cannot be a later writer of the same target. Nodes
            // after it stay readable; the live value provably remains their own result.
            final boolean laterUnknownNode = scan.hasUnknownNodeAfter(scan.writerVisitOrdinal(writer.entry()));
            final Object allowedLastWriter = scan.allowedLastWriter(writer.entry(), writer.target());
            if (laterUnknownNode || scan.lastWriter(writer.target()) != allowedLastWriter) {
                context.withholdLivePostState(writer.entry());
            }
        }
    }

    /** Bounded, selector-only writer scan over one top-level group and its nested descendants. */
    private static final class WriterScan {
        private final VerifiedMemberResolver resolver;
        private final HistoryDecoderRuntime handles;
        private final boolean propertyAuthorized;
        private final boolean simpleAuthorized;
        private final boolean listAuthorized;
        private final boolean keyformGridAuthorized;
        private final boolean formAnimationAuthorized;
        private final boolean formAnimationAllAuthorized;
        private final java.util.IdentityHashMap<Object, Boolean> visited = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<Object, Object> lastWriters = new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<Object, Object> keyformGridKeyformsLists =
                new java.util.IdentityHashMap<>();
        private final java.util.IdentityHashMap<Object, Object> companionListUndos = new java.util.IdentityHashMap<>();
        private final List<Writer> writers = new ArrayList<>();
        private final List<Object> writerEntries = new ArrayList<>();
        private final java.util.IdentityHashMap<Object, Integer> writerVisitOrdinals =
                new java.util.IdentityHashMap<>();
        private int maxUnknownVisitOrdinal = -1;
        private int visits;
        private int nodes;
        private boolean complete = true;

        private WriterScan(
                final VerifiedMemberResolver resolver,
                final HistoryDecoderRuntime handles,
                final boolean propertyAuthorized,
                final boolean simpleAuthorized,
                final boolean listAuthorized,
                final boolean keyformGridAuthorized,
                final boolean formAnimationAuthorized,
                final boolean formAnimationAllAuthorized) {
            this.resolver = resolver;
            this.handles = handles;
            this.propertyAuthorized = propertyAuthorized;
            this.simpleAuthorized = simpleAuthorized;
            this.listAuthorized = listAuthorized;
            this.keyformGridAuthorized = keyformGridAuthorized;
            this.formAnimationAuthorized = formAnimationAuthorized;
            this.formAnimationAllAuthorized = formAnimationAllAuthorized;
        }

        private void root(
                final Object entry,
                final List<?> children,
                final int projectedCount,
                final int depth,
                final int count) {
            if (!enter(entry, depth)) return;
            scanChildren(children, projectedCount, depth);
            if (count != children.size() || children.size() > MAX_GROUP_CHILDREN) {
                complete = false;
            }
        }

        private boolean scanEntry(final Object entry, final int depth, final Object precedingKeyformGridEntry) {
            if (!enter(entry, depth)) return false;
            final int visitOrdinal = visits++;

            if (propertyAuthorized) {
                final boolean propertyUndo;
                try {
                    propertyUndo = handles.isExactClass("cubism.editor-history.semantic.property.class", entry);
                } catch (RuntimeException unavailable) {
                    maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                    return false;
                }
                if (propertyUndo) {
                    writerEntries.add(entry);
                    writerVisitOrdinals.put(entry, visitOrdinal);
                    final Object target;
                    try {
                        target = handles.property().propertyObject().invoke(entry);
                    } catch (RuntimeException unavailable) {
                        complete = false;
                        return false;
                    }
                    if (target == null) {
                        complete = false;
                    } else {
                        writers.add(new Writer(entry, target));
                        lastWriters.put(target, entry);
                    }
                    return false;
                }
            }

            if (simpleAuthorized) {
                final boolean simple;
                try {
                    simple = handles.isExactClass("cubism.editor-history.semantic.simple.class", entry);
                } catch (RuntimeException unavailable) {
                    maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                    return false;
                }
                if (simple) {
                    writerEntries.add(entry);
                    writerVisitOrdinals.put(entry, visitOrdinal);
                    final Object target;
                    try {
                        target = handles.domain().simpleTarget().invoke(entry);
                    } catch (RuntimeException unavailable) {
                        complete = false;
                        return false;
                    }
                    if (target == null) {
                        complete = false;
                    } else {
                        final SimpleUndoWriterTargetResolver.TargetResolution resolution =
                                SimpleUndoWriterTargetResolver.resolveWriterTargets(
                                        resolver,
                                        NativeHistoryDecodeContext.writerTargetLookup(resolver, handles),
                                        target);
                        if (!resolution.resolved() || resolution.targets().isEmpty()) {
                            complete = false;
                            return false;
                        }
                        for (final Object resolvedTarget : resolution.targets()) {
                            writers.add(new Writer(entry, resolvedTarget));
                            lastWriters.put(resolvedTarget, entry);
                        }
                    }
                    return false;
                }
            }

            if (keyformGridAuthorized) {
                final boolean keyformGridUndo;
                try {
                    keyformGridUndo =
                            handles.isExactClass("cubism.editor-history.semantic.keyform-grid-undo.class", entry);
                } catch (RuntimeException unavailable) {
                    maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                    return false;
                }
                if (keyformGridUndo) {
                    writerEntries.add(entry);
                    writerVisitOrdinals.put(entry, visitOrdinal);
                    final Object target;
                    final Object keyformsList;
                    try {
                        target = KeyFormGridUndoDecoder.keyformGridUndoTarget(handles)
                                .invoke(entry);
                        keyformsList = target == null
                                ? null
                                : KeyFormGridUndoDecoder.controllableSourceKeyforms(handles)
                                        .invoke(target);
                    } catch (RuntimeException unavailable) {
                        complete = false;
                        return false;
                    }
                    if (target == null || !(keyformsList instanceof List<?>)) {
                        complete = false;
                        return false;
                    }
                    writers.add(new Writer(entry, target));
                    lastWriters.put(target, entry);
                    writers.add(new Writer(entry, keyformsList));
                    lastWriters.put(keyformsList, entry);
                    keyformGridKeyformsLists.put(entry, keyformsList);
                    return true;
                }
            }

            if (listAuthorized) {
                final boolean listUndo;
                try {
                    listUndo = handles.isExactClass("cubism.editor-history.semantic.list.class", entry);
                } catch (RuntimeException unavailable) {
                    maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                    return false;
                }
                if (listUndo) {
                    writerEntries.add(entry);
                    writerVisitOrdinals.put(entry, visitOrdinal);
                    final Object targetList;
                    try {
                        targetList = handles.core().listTarget().invoke(entry);
                    } catch (RuntimeException unavailable) {
                        complete = false;
                        return false;
                    }
                    if (!(targetList instanceof List<?> targets)
                            || targets.size() > NativeHistoryDecodeContext.MAX_NODES) {
                        complete = false;
                        return false;
                    }
                    if (precedingKeyformGridEntry != null
                            && keyformGridKeyformsLists.get(precedingKeyformGridEntry) == targetList) {
                        companionListUndos.put(precedingKeyformGridEntry, entry);
                    }
                    writers.add(new Writer(entry, targetList));
                    lastWriters.put(targetList, entry);
                    for (final Object element : targets) {
                        if (element != null) {
                            writers.add(new Writer(entry, element));
                            lastWriters.put(element, entry);
                        }
                    }
                    return false;
                }
            }

            if (formAnimationAuthorized
                    && scanFormAnimationWriter(
                            entry,
                            visitOrdinal,
                            "cubism.editor-history.semantic.form-animation.class",
                            "cubism.editor-history.semantic.form-animation.form-animation-set")) {
                return false;
            }

            if (formAnimationAllAuthorized
                    && scanFormAnimationWriter(
                            entry,
                            visitOrdinal,
                            "cubism.editor-history.semantic.form-animation-all.class",
                            "cubism.editor-history.semantic.form-animation-all.form-animation-set")) {
                return false;
            }

            if (NativeHistoryDecoderRegistry.authorized(
                    resolver, EditorHistorySemanticSelectorContract.SELECTION_REQUIRED_ALIASES)) {
                try {
                    if (handles.isExactClass("cubism.editor-history.semantic.selection.class", entry)) {
                        return false;
                    }
                } catch (RuntimeException unavailable) {
                    // Fall through to normal classification when selection selector is unavailable.
                }
            }

            if (NativeHistoryDecoderRegistry.authorized(
                    resolver, EditorHistorySemanticSelectorContract.CUSTOM_EMPTY_UNDO_REQUIRED_ALIASES)) {
                try {
                    if (handles.isExactClass("cubism.editor-history.semantic.custom-empty-undo.class", entry)) {
                        return false;
                    }
                } catch (RuntimeException unavailable) {
                    // Fall through to normal classification when custom-empty-undo selector is unavailable.
                }
            }

            final boolean group;
            try {
                group = handles.isExactClass("cubism.editor-history.semantic.group.class", entry);
            } catch (RuntimeException unavailable) {
                maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                return false;
            }
            if (!group) {
                // An unknown leaf class is positioned in child order even without a mapping;
                // it only withholds writers visited before it (see withholdEarlierWriters).
                maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                return false;
            }
            final Object rawChildren;
            final Object rawCount;
            try {
                rawChildren = handles.group().groupEdits().invoke(entry);
                rawCount = handles.group().groupCount().invoke(entry);
            } catch (RuntimeException unavailable) {
                complete = false;
                return false;
            }
            if (!(rawChildren instanceof List<?> children) || !(rawCount instanceof Integer count)) {
                complete = false;
                return false;
            }
            final int projectedCount = Math.min(children.size(), MAX_GROUP_CHILDREN);
            scanChildren(children, projectedCount, depth);
            if (count != children.size() || children.size() > MAX_GROUP_CHILDREN) {
                complete = false;
            }
            return false;
        }

        private boolean scanFormAnimationWriter(
                final Object entry, final int visitOrdinal, final String classAlias, final String targetAlias) {
            final boolean matches;
            try {
                matches = handles.isExactClass(classAlias, entry);
            } catch (RuntimeException unavailable) {
                maxUnknownVisitOrdinal = Math.max(maxUnknownVisitOrdinal, visitOrdinal);
                return true;
            }
            if (!matches) {
                return false;
            }
            writerEntries.add(entry);
            writerVisitOrdinals.put(entry, visitOrdinal);
            final Object target;
            try {
                target = handles.catalogMethod(targetAlias).invoke(entry);
            } catch (RuntimeException unavailable) {
                complete = false;
                return true;
            }
            if (target == null) {
                complete = false;
            } else {
                writers.add(new Writer(entry, target));
                lastWriters.put(target, entry);
            }
            return true;
        }

        private void scanChildren(final List<?> children, final int projectedCount, final int parentDepth) {
            Object precedingKeyformGridEntry = null;
            for (int index = 0; index < projectedCount; index++) {
                final Object child = children.get(index);
                final boolean isKeyformGridEntry = scanEntry(child, parentDepth + 1, precedingKeyformGridEntry);
                precedingKeyformGridEntry = isKeyformGridEntry ? child : null;
            }
        }

        private boolean enter(final Object entry, final int depth) {
            if (entry == null
                    || depth > NativeHistoryDecodeContext.MAX_DEPTH
                    || nodes >= NativeHistoryDecodeContext.MAX_NODES
                    || visited.containsKey(entry)) {
                complete = false;
                return false;
            }
            visited.put(entry, Boolean.TRUE);
            nodes++;
            return true;
        }

        private boolean complete() {
            return complete;
        }

        private List<Writer> writers() {
            return writers;
        }

        private List<Object> writerEntries() {
            return writerEntries;
        }

        private Integer writerVisitOrdinal(final Object writerEntry) {
            return writerVisitOrdinals.get(writerEntry);
        }

        private boolean hasUnknownNodeAfter(final Integer ordinal) {
            return ordinal != null && maxUnknownVisitOrdinal > ordinal;
        }

        private Object lastWriter(final Object target) {
            return lastWriters.get(target);
        }

        private Object allowedLastWriter(final Object writerEntry, final Object target) {
            if (keyformGridKeyformsLists.get(writerEntry) == target) {
                final Object companion = companionListUndos.get(writerEntry);
                if (companion != null) {
                    return companion;
                }
            }
            return writerEntry;
        }

        private record Writer(Object entry, Object target) {}
    }

    private static String childLabel(
            final HistoryDecoderRuntime handles, final Object child, final NativeHistoryDecodeContext context) {
        try {
            final Object value = handles.core().entryPresentationName().invoke(child);
            return value instanceof String text ? context.boundedLabel(text) : "History entry";
        } catch (RuntimeException failure) {
            return "History entry";
        }
    }
}
