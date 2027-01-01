package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Decodes {@code SimpleUndo} snapshots targeting {@code CParameterSource} or
 * {@code CParameterGroup} into field-level {@link HistoryChange} entries.
 *
 * <p>Reuses {@link NativeHistoryDecodeContext#mayReadLiveTarget(Object)} when {@code redoData} is
 * absent on freshly committed entries, and retains the resolved target with
 * {@code history.detail.post-state-unavailable} when live post-state is withheld.</p>
 */
final class ParameterSnapshotUndoDecoder {

    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    private ParameterSnapshotUndoDecoder() {}

    static Optional<NativeHistoryDecodeResult> tryDecode(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        if (target == null || undo == null) {
            return Optional.empty();
        }
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderRuntime handles = context.handles();
        if (NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.PARAMETER_SNAPSHOT_REQUIRED_ALIASES)
                && handles.isExactClass("cubism.editor-model.parameter-source.class", target)
                && handles.isExactClass("cubism.editor-model.parameter-source.class", undo)) {
            return Optional.of(decodeParameter(entry, context.boundedLabel(label), target, undo, redo, context));
        }
        if (NativeHistoryDecoderRegistry.authorized(
                        resolver, EditorHistorySemanticSelectorContract.PARAMETER_GROUP_SNAPSHOT_REQUIRED_ALIASES)
                && handles.isExactClass("cubism.editor-model.parameter-group.class", target)
                && handles.isExactClass("cubism.editor-model.parameter-group.class", undo)) {
            return Optional.of(decodeParameterGroup(entry, context.boundedLabel(label), target, undo, redo, context));
        }
        return Optional.empty();
    }

    private static NativeHistoryDecodeResult decodeParameter(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final HistoryDecoderRuntime handles = context.handles();
        final HistoryTarget historyTarget = resolveParameterTarget(handles, target);
        if (historyTarget.id().isEmpty()) {
            return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
        }
        final Object post = resolvePostState(entry, target, redo, context);
        if (post == null) {
            return targetWithoutPostState(label, historyTarget);
        }
        if (!handles.isExactClass("cubism.editor-model.parameter-source.class", post)) {
            return NativeHistoryDecodeResult.unsupported("history.detail.value-unsupported");
        }
        final List<HistoryChange> changes = new ArrayList<>();
        String degradation =
                compareString(handles, undo, post, "name", "cubism.editor-model.parameter-source.name", changes);
        degradation = first(
                degradation,
                compareFloat(
                        handles, undo, post, "defaultValue", "cubism.editor-model.parameter-source.default", changes));
        degradation = first(
                degradation,
                compareFloat(handles, undo, post, "minValue", "cubism.editor-model.parameter-source.minimum", changes));
        degradation = first(
                degradation,
                compareFloat(handles, undo, post, "maxValue", "cubism.editor-model.parameter-source.maximum", changes));
        degradation = first(
                degradation,
                compareBoolean(handles, undo, post, "repeat", "cubism.editor-model.parameter-source.repeat", changes));
        degradation =
                first(degradation, compareId(handles, undo, post, "cubism.editor-model.parameter-source.id", changes));
        degradation = first(
                degradation,
                compareString(
                        handles,
                        undo,
                        post,
                        "description",
                        "cubism.editor-model.parameter-source.description",
                        changes));
        degradation = first(
                degradation,
                compareBoolean(
                        handles, undo, post, "combined", "cubism.editor-model.parameter-source.combined", changes));
        degradation = first(
                degradation,
                compareNullableGuid(
                        handles,
                        undo,
                        post,
                        "parentGroupGuid",
                        "cubism.editor-model.parameter-source.parent-group-guid",
                        changes));
        degradation = first(
                degradation,
                compareInt(
                        handles,
                        undo,
                        post,
                        "decimalPlaces",
                        "cubism.editor-model.parameter-source.decimal-places",
                        changes));
        degradation = first(
                degradation,
                compareFloat(
                        handles,
                        undo,
                        post,
                        "snapEpsilon",
                        "cubism.editor-model.parameter-source.snap-epsilon",
                        changes));
        degradation = first(degradation, compareParamType(handles, undo, post, changes));
        return finalizeResult(label, historyTarget, changes, degradation);
    }

    private static NativeHistoryDecodeResult decodeParameterGroup(
            final Object entry,
            final String label,
            final Object target,
            final Object undo,
            final Object redo,
            final NativeHistoryDecodeContext context) {
        final HistoryDecoderRuntime handles = context.handles();
        final HistoryTarget historyTarget = resolveParameterGroupTarget(handles, target);
        if (historyTarget.id().isEmpty()) {
            return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
        }
        final Object post = resolvePostState(entry, target, redo, context);
        if (post == null) {
            return targetWithoutPostState(label, historyTarget);
        }
        if (!handles.isExactClass("cubism.editor-model.parameter-group.class", post)) {
            return NativeHistoryDecodeResult.unsupported("history.detail.value-unsupported");
        }
        final List<HistoryChange> changes = new ArrayList<>();
        String degradation =
                compareString(handles, undo, post, "name", "cubism.editor-model.parameter-group.name", changes);
        degradation = first(degradation, compareLabelColor(handles, undo, post, changes));
        degradation =
                first(degradation, compareId(handles, undo, post, "cubism.editor-model.parameter-group.id", changes));
        degradation = first(
                degradation,
                compareString(
                        handles,
                        undo,
                        post,
                        "description",
                        "cubism.editor-model.parameter-group.description",
                        changes));
        degradation = first(
                degradation,
                compareNullableGuid(
                        handles,
                        undo,
                        post,
                        "parentGroupGuid",
                        "cubism.editor-model.parameter-group.parent-group-guid",
                        changes));
        degradation = first(
                degradation,
                compareGuidList(
                        handles, undo, post, "childGuids", "cubism.editor-model.parameter-group.child-guids", changes));
        degradation = first(
                degradation,
                compareBoolean(
                        handles,
                        undo,
                        post,
                        "folderIsOpened",
                        "cubism.editor-model.parameter-group.folder-is-opened",
                        changes));
        return finalizeResult(label, historyTarget, changes, degradation);
    }

    private static Object resolvePostState(
            final Object entry, final Object target, final Object redo, final NativeHistoryDecodeContext context) {
        if (redo != null) {
            return redo;
        }
        if (context.mayReadLiveTarget(entry)) {
            return target;
        }
        return null;
    }

    private static NativeHistoryDecodeResult targetWithoutPostState(final String label, final HistoryTarget target) {
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }

    private static NativeHistoryDecodeResult finalizeResult(
            final String label,
            final HistoryTarget target,
            final List<HistoryChange> changes,
            final String degradation) {
        if (changes.isEmpty() && degradation.isEmpty()) {
            return NativeHistoryDecodeResult.noChange("history.detail.unchanged-basic-data");
        }
        final HistoryAction.DetailLevel level =
                degradation.isEmpty() ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL;
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                level,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.copyOf(changes),
                Optional.empty(),
                degradation.isEmpty() ? Optional.empty() : Optional.of(degradation)));
    }

    private static HistoryTarget resolveParameterTarget(final HistoryDecoderRuntime handles, final Object source) {
        final Object rawId = handles.core().parameterSourceId().invoke(source);
        final String id =
                rawId == null ? "" : semanticString(handles.core().idValue().invoke(rawId));
        final String name = semanticString(handles.core().parameterSourceName().invoke(source));
        return new HistoryTarget(
                "PARAMETER",
                id.isEmpty() ? Optional.empty() : Optional.of(id),
                name.isEmpty() ? Optional.empty() : Optional.of(name));
    }

    private static HistoryTarget resolveParameterGroupTarget(final HistoryDecoderRuntime handles, final Object source) {
        final Object rawId = handles.core().parameterGroupId().invoke(source);
        final String id =
                rawId == null ? "" : semanticString(handles.core().idValue().invoke(rawId));
        final String name = semanticString(handles.core().parameterGroupName().invoke(source));
        return new HistoryTarget(
                "PARAMETER_GROUP",
                id.isEmpty() ? Optional.empty() : Optional.of(id),
                name.isEmpty() ? Optional.empty() : Optional.of(name));
    }

    private static String compareParamType(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final List<HistoryChange> changes) {
        if (!handles.core().hasParameterSourceParamType()) {
            throw HistoryDecoderRuntime.missing("cubism.editor-model.parameter-source.param-type");
        }
        final Object rawBefore = handles.core().parameterSourceParamType().invoke(before);
        final Object rawAfter = handles.core().parameterSourceParamType().invoke(after);
        if (!(rawBefore instanceof Enum<?> leftEnum) || !(rawAfter instanceof Enum<?> rightEnum)) {
            return "history.value-codec-unavailable";
        }
        final String left = HistoryEnumValueEncoder.encode(HistoryEnumValueEncoder.Domain.PARAMETER_TYPE, leftEnum);
        final String right = HistoryEnumValueEncoder.encode(HistoryEnumValueEncoder.Domain.PARAMETER_TYPE, rightEnum);
        if (left.equals(right)) {
            return "";
        }
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(setChange("paramType", left, right));
        return "";
    }

    static Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> fieldCoverageManifest() {
        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> manifest = new LinkedHashMap<>();
        manifest.put(
                "cubism.editor-model.parameter-source.class",
                new BasicDataUndoDecoder.PayloadFieldCoverage(
                        Set.of(
                                "name",
                                "defaultValue",
                                "minValue",
                                "maxValue",
                                "isRepeat",
                                "id",
                                "description",
                                "combined",
                                "parentGroupGuid",
                                "decimalPlaces",
                                "snapEpsilon",
                                "paramType"),
                        Map.of(
                                "guid",
                                "Immutable internal GUID identity",
                                "_modelSource",
                                "Parent model source back-reference",
                                "treeAccess",
                                "Internal inspector tree accessor")));
        manifest.put(
                "cubism.editor-model.parameter-group.class",
                new BasicDataUndoDecoder.PayloadFieldCoverage(
                        Set.of(
                                "name",
                                "labelColor",
                                "id",
                                "description",
                                "parentGroupGuid",
                                "_childGuids",
                                "folderIsOpened"),
                        Map.of(
                                "guid",
                                "Immutable internal GUID identity",
                                "_modelSource",
                                "Parent model source back-reference",
                                "treeAccess",
                                "Internal inspector tree accessor",
                                "handler",
                                "Internal parameter group event handler reference",
                                "groupUID",
                                "Immutable internal group UID string")));
        return Collections.unmodifiableMap(manifest);
    }

    private static String compareString(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String property,
            final String alias,
            final List<HistoryChange> changes) {
        final BoundedString left = boundedString(handles.catalogMethod(alias).invoke(before));
        final BoundedString right = boundedString(handles.catalogMethod(alias).invoke(after));
        if (left.invalid() || right.invalid()) {
            return "history.value-codec-unavailable";
        }
        final boolean truncated = left.truncated() || right.truncated();
        if (!left.value().equals(right.value())) {
            if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                return "history.detail.node-or-depth-limit";
            }
            changes.add(setChange(property, left.value(), right.value()));
        }
        return truncated ? "history.detail.node-or-depth-limit" : "";
    }

    private static String compareFloat(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String property,
            final String alias,
            final List<HistoryChange> changes) {
        final Object rawBefore = handles.catalogMethod(alias).invoke(before);
        final Object rawAfter = handles.catalogMethod(alias).invoke(after);
        if (!(rawBefore instanceof Number left)
                || !(rawAfter instanceof Number right)
                || !Float.isFinite(left.floatValue())
                || !Float.isFinite(right.floatValue())) {
            return "history.value-codec-unavailable";
        }
        if (Float.compare(left.floatValue(), right.floatValue()) == 0) {
            return "";
        }
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(setChange(property, Float.toString(left.floatValue()), Float.toString(right.floatValue())));
        return "";
    }

    private static String compareBoolean(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String property,
            final String alias,
            final List<HistoryChange> changes) {
        final Object rawBefore = handles.catalogMethod(alias).invoke(before);
        final Object rawAfter = handles.catalogMethod(alias).invoke(after);
        if (!(rawBefore instanceof Boolean left) || !(rawAfter instanceof Boolean right)) {
            return "history.value-codec-unavailable";
        }
        if (left.booleanValue() == right.booleanValue()) {
            return "";
        }
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(setChange(property, HistoryVocabulary.encodeBoolean(left), HistoryVocabulary.encodeBoolean(right)));
        return "";
    }

    private static String compareInt(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String property,
            final String alias,
            final List<HistoryChange> changes) {
        final Integer left = exactInt(handles.catalogMethod(alias).invoke(before));
        final Integer right = exactInt(handles.catalogMethod(alias).invoke(after));
        if (left == null || right == null) {
            return "history.value-codec-unavailable";
        }
        if (left.intValue() == right.intValue()) {
            return "";
        }
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(setChange(property, Integer.toString(left), Integer.toString(right)));
        return "";
    }

    private static Integer exactInt(final Object value) {
        if (value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).intValue();
        }
        if (value instanceof Long l) {
            final long v = l.longValue();
            return (v >= Integer.MIN_VALUE && v <= Integer.MAX_VALUE) ? (int) v : null;
        }
        if (value instanceof Float || value instanceof Double) {
            final double d = ((Number) value).doubleValue();
            if (!Double.isFinite(d) || Math.rint(d) != d || d < Integer.MIN_VALUE || d > Integer.MAX_VALUE) {
                return null;
            }
            return (int) d;
        }
        return null;
    }

    private static String compareId(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String alias,
            final List<HistoryChange> changes) {
        final BoundedString left = idValue(handles, handles.catalogMethod(alias).invoke(before));
        final BoundedString right =
                idValue(handles, handles.catalogMethod(alias).invoke(after));
        if (left.invalid() || right.invalid()) {
            return "history.value-codec-unavailable";
        }
        final boolean truncated = left.truncated() || right.truncated();
        if (!left.value().equals(right.value())) {
            if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                return "history.detail.node-or-depth-limit";
            }
            changes.add(setChange("id", left.value(), right.value()));
        }
        return truncated ? "history.detail.node-or-depth-limit" : "";
    }

    private static String compareNullableGuid(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String property,
            final String alias,
            final List<HistoryChange> changes) {
        final BoundedString left =
                guidValue(handles, handles.catalogMethod(alias).invoke(before));
        final BoundedString right =
                guidValue(handles, handles.catalogMethod(alias).invoke(after));
        if (left.invalid() || right.invalid()) {
            return "history.value-codec-unavailable";
        }
        final boolean truncated = left.truncated() || right.truncated();
        if (!left.value().equals(right.value())) {
            if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                return "history.detail.node-or-depth-limit";
            }
            changes.add(setChange(property, left.value(), right.value()));
        }
        return truncated ? "history.detail.node-or-depth-limit" : "";
    }

    private static String compareGuidList(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final String property,
            final String alias,
            final List<HistoryChange> changes) {
        final Object rawBefore = handles.catalogMethod(alias).invoke(before);
        final Object rawAfter = handles.catalogMethod(alias).invoke(after);
        if ((rawBefore != null && !(rawBefore instanceof Collection<?>))
                || (rawAfter != null && !(rawAfter instanceof Collection<?>))) {
            return "history.value-codec-unavailable";
        }
        final FormattedGuidList left = formatGuidList(handles, (Collection<?>) rawBefore);
        final FormattedGuidList right = formatGuidList(handles, (Collection<?>) rawAfter);
        if (left.invalid() || right.invalid()) {
            return "history.value-codec-unavailable";
        }
        final boolean truncated = left.truncated() || right.truncated();
        if (!left.value().equals(right.value())) {
            if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                return "history.detail.node-or-depth-limit";
            }
            changes.add(setChange(property, left.value(), right.value()));
        }
        return truncated ? "history.detail.node-or-depth-limit" : "";
    }

    private static BoundedString idValue(final HistoryDecoderRuntime handles, final Object id) {
        if (id == null) {
            return BoundedString.EMPTY;
        }
        final Object raw = handles.core().idValue().invoke(id);
        if (!(raw instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    private static BoundedString guidValue(final HistoryDecoderRuntime handles, final Object guid) {
        if (guid == null) {
            return BoundedString.EMPTY;
        }
        final Object raw = handles.core().guidValue().invoke(guid);
        if (!(raw instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    private static FormattedGuidList formatGuidList(final HistoryDecoderRuntime handles, final Collection<?> list) {
        if (list == null || list.isEmpty()) {
            return new FormattedGuidList("", false, false);
        }
        final StringBuilder sb = new StringBuilder();
        int visited = 0;
        boolean visitCapExceeded = false;
        for (final Object item : list) {
            if (visited >= NativeHistoryDecodeContext.MAX_NODES) {
                visitCapExceeded = true;
                break;
            }
            visited++;
            if (item == null) {
                continue;
            }
            final Object raw = handles.core().guidValue().invoke(item);
            if (!(raw instanceof String text)) {
                return FormattedGuidList.INVALID;
            }
            final String guid = text.trim();
            if (!guid.isEmpty()) {
                if (sb.length() > 0) {
                    sb.append(',');
                }
                sb.append(guid);
            }
        }
        if (visitCapExceeded) {
            final int omitted = list.size() - visited;
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append('+').append(omitted);
        }
        final String formatted = sb.toString();
        final boolean lengthTruncated = formatted.length() > NativeHistoryDecodeContext.MAX_STRING_LENGTH;
        final String bounded =
                lengthTruncated ? formatted.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH) : formatted;
        return new FormattedGuidList(bounded, visitCapExceeded || lengthTruncated, false);
    }

    private record FormattedGuidList(String value, boolean truncated, boolean invalid) {
        private static final FormattedGuidList INVALID = new FormattedGuidList("", false, true);
    }

    private record BoundedString(String value, boolean truncated, boolean invalid) {
        private static final BoundedString EMPTY = new BoundedString("", false, false);
        private static final BoundedString INVALID = new BoundedString("", false, true);
    }

    private static BoundedString boundedString(final Object value) {
        if (value == null) {
            return BoundedString.EMPTY;
        }
        if (!(value instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    private static BoundedString boundText(final String text) {
        final String trimmed = text.trim();
        if (trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
            return new BoundedString(trimmed, false, false);
        }
        return new BoundedString(trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH), true, false);
    }

    private static String compareLabelColor(
            final HistoryDecoderRuntime handles,
            final Object before,
            final Object after,
            final List<HistoryChange> changes) {
        final Object beforeLabel = handles.core().parameterGroupLabelColor().invoke(before);
        final Object afterLabel = handles.core().parameterGroupLabelColor().invoke(after);
        final String left = labelColorHex(handles, beforeLabel);
        final String right = labelColorHex(handles, afterLabel);
        if (left.equals(right)) {
            return "";
        }
        if (left.isEmpty() || right.isEmpty()) {
            return "history.value-codec-unavailable";
        }
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(setChange("labelColor", left, right));
        return "";
    }

    private static String labelColorHex(final HistoryDecoderRuntime handles, final Object labelColor) {
        if (labelColor == null) {
            return "";
        }
        final Object color = handles.core().labelColorColor().invoke(labelColor);
        if (color == null) {
            return "";
        }
        final Object red = handles.core().colorRed().invoke(color);
        final Object green = handles.core().colorGreen().invoke(color);
        final Object blue = handles.core().colorBlue().invoke(color);
        if (!(red instanceof Number r)
                || !(green instanceof Number g)
                || !(blue instanceof Number b)
                || !validChannel(r.floatValue())
                || !validChannel(g.floatValue())
                || !validChannel(b.floatValue())) {
            return "";
        }
        return String.format(
                Locale.ROOT,
                "#%02x%02x%02x",
                Math.round(r.floatValue() * 255.0F),
                Math.round(g.floatValue() * 255.0F),
                Math.round(b.floatValue() * 255.0F));
    }

    private static boolean validChannel(final float channel) {
        return Float.isFinite(channel) && channel >= 0.0F && channel <= 1.0F;
    }

    private static HistoryChange setChange(final String property, final String before, final String after) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                OBJECT_CONTEXT);
    }

    private static String semanticString(final Object value) {
        if (!(value instanceof String text)) {
            return "";
        }
        final String trimmed = text.trim();
        return trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH
                ? trimmed
                : trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH);
    }

    private static String first(final String current, final String next) {
        return current.isEmpty() ? next : current;
    }
}
