package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryParameterCoordinate;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Decodes only exact list snapshots backed by a reviewed domain descriptor. */
final class ListUndoDecoder implements NativeHistoryDecoder {
    private static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";
    private static final int POINT_DIMENSIONS = 2;
    private static final double FLOAT_ROUNDING_RADIUS = 0.5D;

    /** One exact form family whose snapshots the decoder is allowed to compare. */
    enum FormFamily {
        ART_MESH(
                "cubism.editor-history.semantic.art-mesh-form.class",
                "cubism.editor-history.semantic.art-mesh-form.source",
                EditorHistorySemanticSelectorContract.ART_MESH_FORM_REQUIRED_ALIASES,
                "ART_MESH"),
        ART_PATH(
                "cubism.editor-model.art-path-form.class",
                "cubism.editor-history.semantic.art-path-form.source",
                EditorHistorySemanticSelectorContract.ART_PATH_FORM_REQUIRED_ALIASES,
                "ART_PATH"),
        WARP_DEFORMER(
                "cubism.editor-history.semantic.warp-form.class",
                "cubism.editor-history.semantic.deformer-form.source",
                EditorHistorySemanticSelectorContract.WARP_FORM_REQUIRED_ALIASES,
                "WARP_DEFORMER"),
        ROTATION_DEFORMER(
                "cubism.editor-history.semantic.rotation-form.class",
                "cubism.editor-history.semantic.deformer-form.source",
                EditorHistorySemanticSelectorContract.ROTATION_FORM_REQUIRED_ALIASES,
                "ROTATION_DEFORMER"),
        GLUE(
                "cubism.editor-model.glue-form.class",
                "cubism.editor-history.semantic.glue-form.source",
                EditorHistorySemanticSelectorContract.GLUE_FORM_REQUIRED_ALIASES,
                "GLUE"),
        PART(
                "cubism.editor-model.part-form.class",
                "cubism.editor-history.semantic.part-form.source",
                EditorHistorySemanticSelectorContract.PART_FORM_REQUIRED_ALIASES,
                "PART"),
        ALIAS(
                "cubism.editor-model.alias-form.class",
                "cubism.editor-history.semantic.alias-form.source",
                EditorHistorySemanticSelectorContract.ALIAS_FORM_REQUIRED_ALIASES,
                "ALIAS");

        private final String classAlias;
        private final String sourceAlias;
        private final java.util.Set<String> requiredAliases;
        private final String targetType;

        FormFamily(
                final String classAlias,
                final String sourceAlias,
                final java.util.Set<String> requiredAliases,
                final String targetType) {
            this.classAlias = classAlias;
            this.sourceAlias = sourceAlias;
            this.requiredAliases = requiredAliases;
            this.targetType = targetType;
        }

        String classAlias() {
            return classAlias;
        }

        String sourceAlias() {
            return sourceAlias;
        }

        java.util.Set<String> requiredAliases() {
            return requiredAliases;
        }

        boolean isInstance(final HistoryDecoderCallSites handles, final Object value) {
            return handles.isFormFamilyExactInstance(this, value);
        }

        boolean isInstance(final VerifiedMemberResolver resolver, final Object value) {
            return HistoryDecoderCallSites.withHandles(resolver, handles -> isInstance(handles, value));
        }

        /** {@return the family this value is an exact instance of, or {@code null}} */
        static FormFamily of(final HistoryDecoderCallSites handles, final Object value) {
            if (value == null) {
                return null;
            }
            for (final FormFamily family : handles.authorizedFormFamilies()) {
                if (handles.isFormFamilyExactInstance(family, value)) {
                    return family;
                }
            }
            return null;
        }

        /** {@return the family this value is an exact instance of, or {@code null}} */
        static FormFamily of(final VerifiedMemberResolver resolver, final Object value) {
            return HistoryDecoderCallSites.withHandles(resolver, handles -> of(handles, value));
        }
    }

    @Override
    public NativeHistoryDecodeResult decode(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final int depth,
            final NativeHistoryDecoderRegistry registry) {
        final VerifiedMemberResolver resolver = context.resolver();
        final HistoryDecoderCallSites handles = context.handles();
        if (handles != null) {
            return decodeWithHandles(entry, label, context, resolver, handles);
        }
        return HistoryDecoderCallSites.withHandles(
                resolver, bound -> decodeWithHandles(entry, label, context, resolver, bound));
    }

    private NativeHistoryDecodeResult decodeWithHandles(
            final Object entry,
            final String label,
            final NativeHistoryDecodeContext context,
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles) {
        final Object undoValue = handles.listUndo != null
                ? handles.listUndo.invoke(entry)
                : handles.invoke("cubism.editor-history.semantic.list.undo", entry);
        final Object redoValue = handles.listRedo != null
                ? handles.listRedo.invoke(entry)
                : handles.invoke("cubism.editor-history.semantic.list.redo", entry);
        if (!(undoValue instanceof List<?> undoForms)) {
            return NativeHistoryDecodeResult.unsupported(POST_STATE_UNAVAILABLE);
        }
        if (undoForms.size() > NativeHistoryDecodeContext.MAX_NODES) {
            return NativeHistoryDecodeResult.unsupported("history.detail.node-or-depth-limit");
        }
        final Object afterValue;
        if (redoValue != null) {
            afterValue = redoValue;
        } else if (context.mayReadLiveTarget(entry)) {
            afterValue = handles.listTarget != null
                    ? handles.listTarget.invoke(entry)
                    : handles.invoke("cubism.editor-history.semantic.list.target", entry);
            if (afterValue == null) {
                return formsWithoutPostState(resolver, handles, context.boundedLabel(label), undoForms);
            }
        } else {
            return formsWithoutPostState(resolver, handles, context.boundedLabel(label), undoForms);
        }
        if (!(afterValue instanceof List<?> redoForms)) {
            return NativeHistoryDecodeResult.unsupported("history.detail.value-unsupported");
        }
        if (redoForms.size() > NativeHistoryDecodeContext.MAX_NODES) {
            return NativeHistoryDecodeResult.unsupported("history.detail.node-or-depth-limit");
        }
        for (final FormFamily family : handles.authorizedFormFamilies()) {
            if (allForms(handles, undoForms, family) && allForms(handles, redoForms, family)) {
                return decodeForms(handles, context.boundedLabel(label), undoForms, redoForms, family);
            }
        }
        return DomainUndoDecoder.tryDecodeDomainList(resolver, context.boundedLabel(label), undoForms, redoForms)
                .orElseGet(() -> NativeHistoryDecodeResult.unsupported("history.semantic-operation-unmapped"));
    }

    static NativeHistoryDecodeResult decodeForms(
            final VerifiedMemberResolver resolver,
            final String label,
            final List<?> undoForms,
            final List<?> redoForms,
            final FormFamily family) {
        return HistoryDecoderCallSites.withHandles(
                resolver, handles -> decodeForms(handles, label, undoForms, redoForms, family));
    }

    static NativeHistoryDecodeResult decodeForms(
            final HistoryDecoderCallSites handles,
            final String label,
            final List<?> undoForms,
            final List<?> redoForms,
            final FormFamily family) {
        final Map<String, Object> beforeByGuid = formsByGuid(handles, undoForms);
        final Map<String, Object> afterByGuid = formsByGuid(handles, redoForms);
        if (beforeByGuid.size() != undoForms.size() || afterByGuid.size() != redoForms.size()) {
            return NativeHistoryDecodeResult.unsupported("history.form-scope-unresolved");
        }

        HistoryTarget target = null;
        final List<HistoryChange> changes = new ArrayList<>();
        String degradation = "";
        Object referenceBaseForm = null;
        final Map<Object, MorphTargetIndex> morphIndexBySource = new IdentityHashMap<>();
        for (Map.Entry<String, Object> item : beforeByGuid.entrySet()) {
            final String formId = item.getKey();
            final Object before = item.getValue();
            final Object after = afterByGuid.get(formId);
            if (after == null) {
                continue;
            }
            final Object beforeSource = handles.invokeFormFamilySource(family, before);
            final Object afterSource = handles.invokeFormFamilySource(family, after);
            if (beforeSource == null || afterSource == null) {
                degradation = first(degradation, "history.target-unresolved");
                continue;
            }
            final HistoryTarget beforeTarget = formTarget(handles, beforeSource, family);
            final HistoryTarget afterTarget = formTarget(handles, afterSource, family);
            if (!beforeTarget.equals(afterTarget)) {
                return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
            }
            if (target == null) target = afterTarget;
            else if (!target.equals(afterTarget)) {
                return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
            }
            final ContextProjection beforeContext =
                    editContext(handles, beforeSource, before, formId, morphIndexBySource);
            final ContextProjection afterContext = editContext(handles, afterSource, after, formId, morphIndexBySource);
            if (referenceBaseForm == null && beforeContext.context().kind() == HistoryEditContext.Kind.DEFAULT_FORM) {
                referenceBaseForm = before;
            }
            degradation = first(degradation, beforeContext.degradationCode());
            degradation = first(degradation, afterContext.degradationCode());
            final HistoryEditContext projectedContext;
            if (beforeContext.context().equals(afterContext.context())) {
                projectedContext = afterContext.context();
            } else {
                projectedContext = ContextProjection.degraded("history.form-scope-unresolved")
                        .context();
                degradation = first(degradation, "history.form-scope-unresolved");
            }
            degradation =
                    first(degradation, compareFormValues(handles, before, after, projectedContext, changes, family));
        }
        if (referenceBaseForm == null && !beforeByGuid.isEmpty()) {
            referenceBaseForm = beforeByGuid.values().iterator().next();
        }
        for (Map.Entry<String, Object> item : afterByGuid.entrySet()) {
            final String formId = item.getKey();
            if (beforeByGuid.containsKey(formId)) {
                continue;
            }
            final Object after = item.getValue();
            final Object afterSource = handles.invokeFormFamilySource(family, after);
            if (afterSource == null) {
                return NativeHistoryDecodeResult.unsupported("history.form-scope-unresolved");
            }
            final HistoryTarget afterTarget = formTarget(handles, afterSource, family);
            if (target == null) target = afterTarget;
            else if (!target.equals(afterTarget)) {
                return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
            }
            final ContextProjection addedContext = editContext(handles, afterSource, after, formId, morphIndexBySource);
            if (addedContext.context().kind() != HistoryEditContext.Kind.MORPH_KEYFORM
                    || !addedContext.degradationCode().isEmpty()
                    || changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                return NativeHistoryDecodeResult.unsupported("history.form-scope-unresolved");
            }
            changes.add(new HistoryChange(
                    HistoryChange.Operation.ADD,
                    Optional.of(0),
                    Optional.empty(),
                    Optional.empty(),
                    summarizeMorphForm(handles, after, referenceBaseForm, family),
                    addedContext.context()));
        }
        for (Map.Entry<String, Object> item : beforeByGuid.entrySet()) {
            final String formId = item.getKey();
            if (afterByGuid.containsKey(formId)) {
                continue;
            }
            final Object before = item.getValue();
            final Object beforeSource = handles.invokeFormFamilySource(family, before);
            if (beforeSource == null) {
                return NativeHistoryDecodeResult.unsupported("history.form-scope-unresolved");
            }
            final HistoryTarget beforeTarget = formTarget(handles, beforeSource, family);
            if (target == null) target = beforeTarget;
            else if (!target.equals(beforeTarget)) {
                return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
            }
            final ContextProjection removedContext =
                    editContext(handles, beforeSource, before, formId, morphIndexBySource);
            if (removedContext.context().kind() != HistoryEditContext.Kind.MORPH_KEYFORM
                    || !removedContext.degradationCode().isEmpty()
                    || changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
                return NativeHistoryDecodeResult.unsupported("history.form-scope-unresolved");
            }
            changes.add(new HistoryChange(
                    HistoryChange.Operation.REMOVE,
                    Optional.of(0),
                    Optional.empty(),
                    summarizeMorphForm(handles, before, null, family),
                    Optional.empty(),
                    removedContext.context()));
        }
        if (target == null) {
            return NativeHistoryDecodeResult.unsupported("history.target-unresolved");
        }
        if (changes.isEmpty() && degradation.isEmpty()) {
            return NativeHistoryDecodeResult.noChange("history.detail.unchanged-form");
        }
        if (target.id().isEmpty()) degradation = first(degradation, "history.target-unresolved");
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

    static boolean allForms(final HistoryDecoderCallSites handles, final List<?> forms, final FormFamily family) {
        if (forms.isEmpty()) return false;
        for (Object form : forms) {
            if (!family.isInstance(handles, form)) {
                return false;
            }
        }
        return true;
    }

    static boolean allForms(final VerifiedMemberResolver resolver, final List<?> forms, final FormFamily family) {
        return HistoryDecoderCallSites.withHandles(resolver, handles -> allForms(handles, forms, family));
    }

    private static Map<String, Object> formsByGuid(final HistoryDecoderCallSites handles, final List<?> forms) {
        final Map<String, Object> result = new LinkedHashMap<>();
        for (Object form : forms) {
            final String guid = formGuid(handles, form);
            if (guid.isBlank() || result.put(guid, form) != null) return Map.of();
        }
        return result;
    }

    private static String formGuid(final HistoryDecoderCallSites handles, final Object form) {
        final Object guid = handles.formGuid != null
                ? handles.formGuid.invoke(form)
                : handles.invoke("cubism.editor-history.semantic.form.guid", form);
        if (guid == null) return "";
        final Object value = handles.formGuidValue != null
                ? handles.formGuidValue.invoke(guid)
                : handles.invoke("cubism.editor-model.form-guid.value", guid);
        return semanticString(value);
    }

    /** Keeps the exact form owner when the historical post state is unavailable. */
    static NativeHistoryDecodeResult formTargetWithoutPostState(
            final VerifiedMemberResolver resolver, final String label, final Object form, final FormFamily family) {
        return HistoryDecoderCallSites.withHandles(
                resolver, handles -> formTargetWithoutPostState(handles, label, form, family));
    }

    static NativeHistoryDecodeResult formTargetWithoutPostState(
            final HistoryDecoderCallSites handles, final String label, final Object form, final FormFamily family) {
        final Object source = handles.invokeFormFamilySource(family, form);
        if (source == null) {
            return NativeHistoryDecodeResult.unsupported(POST_STATE_UNAVAILABLE);
        }
        final HistoryTarget target = formTarget(handles, source, family);
        if (target.id().isEmpty()) {
            return NativeHistoryDecodeResult.unsupported(POST_STATE_UNAVAILABLE);
        }
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }

    /** Keeps resolved form owners when a list entry's historical post state is unavailable. */
    private static NativeHistoryDecodeResult formsWithoutPostState(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final String label,
            final List<?> undoForms) {
        for (final FormFamily family : handles.authorizedFormFamilies()) {
            if (!allForms(handles, undoForms, family)) {
                continue;
            }
            final java.util.LinkedHashSet<HistoryTarget> targets = new java.util.LinkedHashSet<>();
            for (final Object form : undoForms) {
                final Object source = handles.invokeFormFamilySource(family, form);
                if (source == null) {
                    continue;
                }
                final HistoryTarget target = formTarget(handles, source, family);
                if (target.id().isPresent()) {
                    targets.add(target);
                }
            }
            if (!targets.isEmpty()) {
                return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                        label,
                        HistoryAction.DetailLevel.PARTIAL,
                        HistoryOrigin.hostUnattributed(),
                        List.copyOf(targets),
                        List.of(),
                        Optional.empty(),
                        Optional.of(POST_STATE_UNAVAILABLE)));
            }
        }
        return DomainUndoDecoder.domainListWithoutPostState(resolver, label, undoForms)
                .orElseGet(() -> NativeHistoryDecodeResult.unsupported(POST_STATE_UNAVAILABLE));
    }

    private static HistoryTarget formTarget(
            final HistoryDecoderCallSites handles, final Object source, final FormFamily family) {
        final Object id;
        final Object idValue;
        if (family == FormFamily.PART) {
            id = handles.partSourceId != null
                    ? handles.partSourceId.invoke(source)
                    : handles.invoke("cubism.editor-model.part-source.id", source);
            idValue = id == null
                    ? null
                    : (handles.partIdValue != null
                            ? handles.partIdValue.invoke(id)
                            : handles.invoke("cubism.editor-model.part-id.value", id));
        } else {
            id = handles.controllableSourceId != null
                    ? handles.controllableSourceId.invoke(source)
                    : handles.invoke("cubism.editor-model.parameter-controllable-source.id", source);
            idValue = id == null
                    ? null
                    : (handles.idValue != null
                            ? handles.idValue.invoke(id)
                            : handles.invoke("cubism.editor-model.id.value", id));
        }
        final Object nameValue = handles.controllableSourceLocalName != null
                ? handles.controllableSourceLocalName.invoke(source)
                : handles.invoke("cubism.editor-model.parameter-controllable-source.local-name", source);
        final String targetId = semanticString(idValue);
        final String targetName = semanticString(nameValue);
        return new HistoryTarget(
                family.targetType,
                targetId.isEmpty() ? Optional.empty() : Optional.of(targetId),
                targetName.isEmpty() ? Optional.empty() : Optional.of(targetName));
    }

    private static ContextProjection editContext(
            final HistoryDecoderCallSites handles, final Object source, final Object form, final String formId) {
        return editContext(handles, source, form, formId, null);
    }

    private static ContextProjection editContext(
            final HistoryDecoderCallSites handles,
            final Object source,
            final Object form,
            final String formId,
            final Map<Object, MorphTargetIndex> morphIndexBySource) {
        final ContextProjection morphProjection =
                tryResolveMorphKeyformContext(handles, source, formId, morphIndexBySource);
        if (morphProjection != null) {
            return morphProjection;
        }
        final Object grid = handles.keyformGrid != null
                ? handles.keyformGrid.invoke(source)
                : handles.invoke("cubism.editor-model.parameter-controllable.keyform-grid", source);
        if (grid == null) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        final Object bindingValue = handles.keyformGridBindings != null
                ? handles.keyformGridBindings.invoke(grid)
                : handles.invoke("cubism.editor-model.keyform-grid.bindings", grid);
        if (!(bindingValue instanceof List<?> bindings)) {
            return ContextProjection.degraded("history.parameter-bindings-unresolved");
        }
        if (bindings.isEmpty()) {
            return new ContextProjection(
                    new HistoryEditContext(HistoryEditContext.Kind.DEFAULT_FORM, Optional.of(formId), List.of()), "");
        }
        final Object guid = handles.formGuid != null
                ? handles.formGuid.invoke(form)
                : handles.invoke("cubism.editor-history.semantic.form.guid", form);
        final Object rowValue = handles.keyformGridFormsForGuid != null
                ? handles.keyformGridFormsForGuid.invoke(grid, guid)
                : handles.invoke("cubism.editor-history.semantic.keyform-grid.forms-for-guid", grid, guid);
        if (!(rowValue instanceof List<?> rows)
                || rows.size() != 1
                || !(handles.keyformOnGridClass != null
                        ? handles.keyformOnGridClass.isExactInstance(rows.get(0))
                        : handles.isExactInstance(
                                "cubism.editor-history.semantic.keyform-on-grid.class", rows.get(0)))) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        final Object accessKey = handles.keyformOnGridAccessKey != null
                ? handles.keyformOnGridAccessKey.invoke(rows.get(0))
                : handles.invoke("cubism.editor-history.semantic.keyform-on-grid.access-key", rows.get(0));
        if (!(handles.keyformAccessKeyClass != null
                ? handles.keyformAccessKeyClass.isExactInstance(accessKey)
                : handles.isExactInstance("cubism.editor-history.semantic.keyform-access-key.class", accessKey))) {
            return ContextProjection.degraded("history.keyform-coordinates-incomplete");
        }
        final Object coordinateValue = handles.keyformAccessKeyCoordinates != null
                ? handles.keyformAccessKeyCoordinates.invoke(accessKey)
                : handles.invoke("cubism.editor-history.semantic.keyform-access-key.coordinates", accessKey);
        if (!(coordinateValue instanceof List<?> coordinates) || coordinates.size() != bindings.size()) {
            return ContextProjection.degraded("history.keyform-coordinates-incomplete");
        }
        final List<HistoryParameterCoordinate> projected = new ArrayList<>(coordinates.size());
        for (int index = 0; index < coordinates.size(); index++) {
            final Object coordinate = coordinates.get(index);
            if (!(handles.keyOnParameterClass != null
                    ? handles.keyOnParameterClass.isExactInstance(coordinate)
                    : handles.isExactInstance("cubism.editor-history.semantic.key-on-parameter.class", coordinate))) {
                return ContextProjection.degraded("history.keyform-coordinates-incomplete");
            }
            final Object binding = handles.keyOnParameterBinding != null
                    ? handles.keyOnParameterBinding.invoke(coordinate)
                    : handles.invoke("cubism.editor-history.semantic.key-on-parameter.binding", coordinate);
            if (binding != bindings.get(index)
                    || !(handles.keyformBindingClass != null
                            ? handles.keyformBindingClass.isExactInstance(binding)
                            : handles.isExactInstance("cubism.editor-model.keyform-binding.class", binding))) {
                return ContextProjection.degraded("history.keyform-coordinates-incomplete");
            }
            final Object parameter = handles.keyformBindingParameter != null
                    ? handles.keyformBindingParameter.invoke(binding)
                    : handles.invoke("cubism.editor-history.semantic.keyform-binding.parameter", binding);
            final Object parameterId = parameter == null
                    ? null
                    : (handles.parameterSourceId != null
                            ? handles.parameterSourceId.invoke(parameter)
                            : handles.invoke("cubism.editor-model.parameter-source.id", parameter));
            final Object parameterIdValue = parameterId == null
                    ? null
                    : (handles.idValue != null
                            ? handles.idValue.invoke(parameterId)
                            : handles.invoke("cubism.editor-model.id.value", parameterId));
            final Object parameterName = parameter == null
                    ? null
                    : (handles.parameterSourceName != null
                            ? handles.parameterSourceName.invoke(parameter)
                            : handles.invoke("cubism.editor-model.parameter-source.name", parameter));
            final Object coordinateNumber = handles.keyOnParameterValue != null
                    ? handles.keyOnParameterValue.invoke(coordinate)
                    : handles.invoke("cubism.editor-history.semantic.key-on-parameter.value", coordinate);
            final String id = semanticString(parameterIdValue);
            if (id.isEmpty() || !(coordinateNumber instanceof Number number) || !Float.isFinite(number.floatValue())) {
                return ContextProjection.degraded("history.keyform-coordinates-incomplete");
            }
            final String name = semanticString(parameterName);
            projected.add(new HistoryParameterCoordinate(
                    new HistoryTarget(
                            "PARAMETER", Optional.of(id), name.isEmpty() ? Optional.empty() : Optional.of(name)),
                    Float.toString(number.floatValue())));
        }
        return new ContextProjection(
                new HistoryEditContext(HistoryEditContext.Kind.KEYFORM, Optional.of(formId), List.copyOf(projected)),
                "");
    }

    /**
     * Checks whether {@code formId} belongs to a {@code KeyFormMorphTarget} on {@code source}.
     *
     * <p>Returns {@code null} when {@code formId} is not a morph-target keyform so callers can fall
     * through to regular {@code KeyformGridSource} resolution. Fails closed to
     * {@code history.form-scope-unresolved} whenever morph-target selectors are partially authorized
     * or the matched morph target has incomplete metadata.</p>
     */
    private static ContextProjection tryResolveMorphKeyformContext(
            final HistoryDecoderCallSites handles,
            final Object source,
            final String formId,
            final Map<Object, MorphTargetIndex> morphIndexBySource) {
        if (handles.morphTargetSet == null) {
            final boolean partiallyConfigured = handles.morphTargets != null
                    || handles.morphTargetKeyformGuid != null
                    || handles.morphTargetKeyValue != null
                    || handles.morphTargetParameterSource != null;
            return partiallyConfigured ? ContextProjection.degraded("history.form-scope-unresolved") : null;
        }
        final MorphTargetIndex index = morphIndexBySource != null
                ? morphIndexBySource.computeIfAbsent(source, key -> MorphTargetIndex.build(handles, key))
                : MorphTargetIndex.build(handles, source);
        return index.resolve(handles, formId);
    }

    private static ContextProjection resolveMatchedMorphTarget(
            final HistoryDecoderCallSites handles, final Object matched, final String formId) {
        if (!handles.isMorphKeyformContextAuthorized()
                || handles.morphTargetKeyValue == null
                || handles.morphTargetParameterSource == null) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        final Object rawKeyValue = handles.morphTargetKeyValue.invoke(matched);
        if (!(rawKeyValue instanceof Number keyNumber) || !Float.isFinite(keyNumber.floatValue())) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        final Object parameter = handles.morphTargetParameterSource.invoke(matched);
        if (parameter == null) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        if (handles.parameterSourceId == null || handles.idValue == null) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        final Object parameterId = handles.parameterSourceId.invoke(parameter);
        final Object parameterIdValue = parameterId == null ? null : handles.idValue.invoke(parameterId);
        final Object parameterName =
                handles.parameterSourceName != null ? handles.parameterSourceName.invoke(parameter) : null;
        final String id = semanticString(parameterIdValue);
        if (id.isEmpty()) {
            return ContextProjection.degraded("history.form-scope-unresolved");
        }
        final String name = semanticString(parameterName);
        final HistoryParameterCoordinate coordinate = new HistoryParameterCoordinate(
                new HistoryTarget("PARAMETER", Optional.of(id), name.isEmpty() ? Optional.empty() : Optional.of(name)),
                Float.toString(keyNumber.floatValue()));
        return new ContextProjection(
                new HistoryEditContext(HistoryEditContext.Kind.MORPH_KEYFORM, Optional.of(formId), List.of(coordinate)),
                "");
    }

    private static Optional<String> summarizeMorphForm(
            final HistoryDecoderCallSites handles,
            final Object form,
            final Object referenceBaseForm,
            final FormFamily family) {
        return switch (family) {
            case ART_MESH -> {
                final Object rawPositions =
                        handles.artMeshFormPositions != null ? handles.artMeshFormPositions.invoke(form) : null;
                if (rawPositions instanceof float[] positions && positions.length % POINT_DIMENSIONS == 0) {
                    yield Optional.of(HistoryVocabulary.encodeValueToken(
                            "POINTS_COUNT", Integer.toString(positions.length / POINT_DIMENSIONS)));
                }
                yield summarizeOpacityToken(handles.drawableFormOpacity, form);
            }
            case WARP_DEFORMER -> summarizeWarpMorphForm(handles, form, referenceBaseForm);
            case ROTATION_DEFORMER -> summarizeRotationMorphForm(handles, form, referenceBaseForm);
            case ART_PATH -> summarizeOpacityToken(handles.drawableFormOpacity, form);
            case GLUE -> {
                final Object raw = handles.glueFormIntensity != null ? handles.glueFormIntensity.invoke(form) : null;
                yield raw instanceof Number number && Float.isFinite(number.floatValue())
                        ? Optional.of(Float.toString(number.floatValue()))
                        : Optional.empty();
            }
            case PART -> summarizeOpacityToken(handles.partFormOpacity, form);
            case ALIAS -> summarizeOpacityToken(handles.aliasFormOpacity, form);
        };
    }

    private static Optional<String> summarizeWarpMorphForm(
            final HistoryDecoderCallSites handles, final Object form, final Object referenceBaseForm) {
        final Object rawOpacity = handles.deformerFormOpacity != null ? handles.deformerFormOpacity.invoke(form) : null;
        final Object rawPositions = handles.warpFormPositions != null ? handles.warpFormPositions.invoke(form) : null;
        if (referenceBaseForm != null
                && rawOpacity instanceof Number afterOpacity
                && Float.isFinite(afterOpacity.floatValue())
                && rawPositions instanceof float[] afterPositions
                && afterPositions.length % POINT_DIMENSIONS == 0) {
            final Object baseOpacityRaw = handles.deformerFormOpacity.invoke(referenceBaseForm);
            final Object basePositionsRaw = handles.warpFormPositions.invoke(referenceBaseForm);
            if (baseOpacityRaw instanceof Number baseOpacity
                    && Float.isFinite(baseOpacity.floatValue())
                    && basePositionsRaw instanceof float[] basePositions
                    && Float.compare(baseOpacity.floatValue(), afterOpacity.floatValue()) != 0
                    && changedPoints(basePositions, afterPositions) == 0) {
                return Optional.of(
                        HistoryVocabulary.encodeValueToken("OPACITY_VALUE", Float.toString(afterOpacity.floatValue())));
            }
        }
        if (rawPositions instanceof float[] positions && positions.length % POINT_DIMENSIONS == 0) {
            return Optional.of(HistoryVocabulary.encodeValueToken(
                    "POINTS_COUNT", Integer.toString(positions.length / POINT_DIMENSIONS)));
        }
        return summarizeOpacityToken(handles.deformerFormOpacity, form);
    }

    private static Optional<String> summarizeRotationMorphForm(
            final HistoryDecoderCallSites handles, final Object form, final Object referenceBaseForm) {
        final Object rawOpacity = handles.deformerFormOpacity != null ? handles.deformerFormOpacity.invoke(form) : null;
        if (referenceBaseForm != null
                && rawOpacity instanceof Number afterOpacity
                && Float.isFinite(afterOpacity.floatValue())) {
            final Object baseOpacityRaw = handles.deformerFormOpacity.invoke(referenceBaseForm);
            if (baseOpacityRaw instanceof Number baseOpacity
                    && Float.isFinite(baseOpacity.floatValue())
                    && Float.compare(baseOpacity.floatValue(), afterOpacity.floatValue()) != 0
                    && sameRotationTransform(handles, referenceBaseForm, form)) {
                return Optional.of(
                        HistoryVocabulary.encodeValueToken("OPACITY_VALUE", Float.toString(afterOpacity.floatValue())));
            }
        }
        final Object rawAngle = handles.rotationFormAngle != null ? handles.rotationFormAngle.invoke(form) : null;
        if (rawAngle instanceof Number angle && Float.isFinite(angle.floatValue())) {
            return Optional.of(Float.toString(angle.floatValue()));
        }
        return summarizeOpacityToken(handles.deformerFormOpacity, form);
    }

    private static boolean sameRotationTransform(
            final HistoryDecoderCallSites handles, final Object left, final Object right) {
        return sameFiniteFloat(handles.rotationFormAngle, left, right)
                && sameFiniteFloat(handles.rotationFormOriginX, left, right)
                && sameFiniteFloat(handles.rotationFormOriginY, left, right)
                && sameFiniteFloat(handles.rotationFormScale, left, right)
                && sameBoolean(handles.rotationFormReflectX, left, right)
                && sameBoolean(handles.rotationFormReflectY, left, right);
    }

    private static boolean sameFiniteFloat(final VerifiedMethodCallSite site, final Object left, final Object right) {
        if (site == null) {
            return false;
        }
        final Object a = site.invoke(left);
        final Object b = site.invoke(right);
        return a instanceof Number na
                && b instanceof Number nb
                && Float.isFinite(na.floatValue())
                && Float.isFinite(nb.floatValue())
                && Float.compare(na.floatValue(), nb.floatValue()) == 0;
    }

    private static boolean sameBoolean(final VerifiedMethodCallSite site, final Object left, final Object right) {
        if (site == null) {
            return false;
        }
        final Object a = site.invoke(left);
        final Object b = site.invoke(right);
        return a instanceof Boolean ba && b instanceof Boolean bb && ba.booleanValue() == bb.booleanValue();
    }

    private static Optional<String> summarizeOpacityToken(final VerifiedMethodCallSite site, final Object form) {
        if (site == null) {
            return Optional.empty();
        }
        final Object raw = site.invoke(form);
        if (raw instanceof Number number && Float.isFinite(number.floatValue())) {
            return Optional.of(
                    HistoryVocabulary.encodeValueToken("OPACITY_VALUE", Float.toString(number.floatValue())));
        }
        return Optional.empty();
    }

    static ArtMeshPropertyCapture captureProperty(
            final VerifiedMemberResolver resolver, final Object form, final String property) {
        return HistoryDecoderCallSites.withHandles(resolver, handles -> {
            if (!handles.isFormFamilyAuthorized(FormFamily.ART_MESH)
                    || !handles.isFormFamilyExactInstance(FormFamily.ART_MESH, form)) {
                throw new IllegalStateException("Artmesh capture selectors unavailable");
            }
            final String guid = formGuid(handles, form);
            if (guid.isEmpty()) throw new IllegalStateException("form identity unavailable");
            final Object source = handles.invokeFormFamilySource(FormFamily.ART_MESH, form);
            final HistoryTarget target = formTarget(handles, source, FormFamily.ART_MESH);
            if (target.id().isEmpty()) throw new IllegalStateException("target identity unavailable");
            final ContextProjection context = editContext(handles, source, form, guid);
            final String value;
            switch (property) {
                case "opacity" -> {
                    final Object raw = handles.invoke("cubism.editor-model.drawable-form.opacity", form);
                    if (!(raw instanceof Number number) || !validChannel(number.floatValue())) {
                        throw new IllegalStateException("invalid opacity");
                    }
                    value = Float.toString(number.floatValue());
                }
                case "drawOrder" -> {
                    final Object raw = handles.invoke("cubism.editor-model.drawable-form.draw-order", form);
                    if (!(raw instanceof Integer number)) throw new IllegalStateException("invalid draw order");
                    value = Integer.toString(number);
                }
                case "multiplyColor", "screenColor" -> {
                    if (!handles.isFloatColorAlphaAuthorized()) {
                        throw new IllegalStateException("color alpha unavailable");
                    }
                    final Object raw = handles.invoke(
                            property.equals("multiplyColor")
                                    ? "cubism.editor-model.drawable-form.multiply-color"
                                    : "cubism.editor-model.drawable-form.screen-color",
                            form);
                    final String encoded = color(handles, raw);
                    if (encoded.isEmpty()) {
                        throw new IllegalStateException("invalid color");
                    }
                    value = encoded;
                }
                default -> throw new IllegalArgumentException("unmapped Artmesh property");
            }
            return new ArtMeshPropertyCapture(target, context.context(), property, value, context.degradationCode());
        });
    }

    private static String compareFormValues(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final FormFamily family) {
        return switch (family) {
            case ART_MESH -> {
                String degradation = addNumberChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "opacity",
                        "cubism.editor-model.drawable-form.opacity");
                degradation = first(
                        degradation,
                        addIntegerChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "drawOrder",
                                "cubism.editor-model.drawable-form.draw-order"));
                degradation = first(
                        degradation,
                        addColorChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "multiplyColor",
                                "cubism.editor-model.drawable-form.multiply-color"));
                degradation = first(
                        degradation,
                        addColorChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "screenColor",
                                "cubism.editor-model.drawable-form.screen-color"));
                degradation = first(
                        degradation,
                        addPositionsChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "cubism.editor-model.art-mesh-form.positions",
                                "vertexPositions"));
                yield degradation;
            }
            case ART_PATH -> {
                String degradation = addNumberChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "opacity",
                        "cubism.editor-model.drawable-form.opacity");
                degradation = first(
                        degradation,
                        addIntegerChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "drawOrder",
                                "cubism.editor-model.drawable-form.draw-order"));
                degradation = first(
                        degradation,
                        addColorChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "multiplyColor",
                                "cubism.editor-model.drawable-form.multiply-color"));
                degradation = first(
                        degradation,
                        addColorChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "screenColor",
                                "cubism.editor-model.drawable-form.screen-color"));
                degradation =
                        first(degradation, addArtPathControlPointsChanges(handles, before, after, context, changes));
                yield degradation;
            }
            case WARP_DEFORMER -> {
                String degradation = addNumberChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "opacity",
                        "cubism.editor-model.deformer-form.opacity");
                degradation = first(
                        degradation,
                        addColorChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "multiplyColor",
                                "cubism.editor-model.deformer-form.multiply-color"));
                degradation = first(
                        degradation,
                        addColorChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "screenColor",
                                "cubism.editor-model.deformer-form.screen-color"));
                degradation = first(
                        degradation,
                        addPositionsChange(
                                handles,
                                before,
                                after,
                                context,
                                changes,
                                "cubism.editor-model.warp-form.positions",
                                "controlPointPositions"));
                yield degradation;
            }
            case ROTATION_DEFORMER -> compareRotationForm(handles, before, after, context, changes);
            case GLUE ->
                addNumberChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "intensity",
                        "cubism.editor-model.glue-form.intensity");
            case PART -> comparePartForm(handles, before, after, context, changes);
            case ALIAS -> compareAliasForm(handles, before, after, context, changes);
        };
    }

    private static String comparePartForm(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes) {
        String degradation = addIntegerChange(
                handles, before, after, context, changes, "drawOrder", "cubism.editor-model.part-form.draw-order");
        if (handles.hasMethod("cubism.editor-model.part-form.opacity")) {
            degradation = first(
                    degradation,
                    addNumberChange(
                            handles,
                            before,
                            after,
                            context,
                            changes,
                            "opacity",
                            "cubism.editor-model.part-form.opacity"));
        }
        if (handles.hasMethod("cubism.editor-model.part-form.multiply-color")) {
            degradation = first(
                    degradation,
                    addColorChange(
                            handles,
                            before,
                            after,
                            context,
                            changes,
                            "multiplyColor",
                            "cubism.editor-model.part-form.multiply-color"));
        }
        if (handles.hasMethod("cubism.editor-model.part-form.screen-color")) {
            degradation = first(
                    degradation,
                    addColorChange(
                            handles,
                            before,
                            after,
                            context,
                            changes,
                            "screenColor",
                            "cubism.editor-model.part-form.screen-color"));
        }
        return degradation;
    }

    private static String compareAliasForm(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes) {
        String degradation = addIntegerChange(
                handles, before, after, context, changes, "drawOrder", "cubism.editor-model.alias-form.draw-order");
        degradation = first(
                degradation,
                addNumberChange(
                        handles, before, after, context, changes, "opacity", "cubism.editor-model.alias-form.opacity"));
        degradation = first(
                degradation,
                addColorChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "multiplyColor",
                        "cubism.editor-model.alias-form.multiply-color"));
        degradation = first(
                degradation,
                addColorChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "screenColor",
                        "cubism.editor-model.alias-form.screen-color"));
        return degradation;
    }

    /**
     * Compares one rotation-deformer form pair scalar by scalar.
     *
     * <p>The origin pair is reported as one {@code origin} change: a rotation deformer's anchor is
     * a single point, so reporting the axes separately would invent two facts out of one edit.</p>
     */
    private static String compareRotationForm(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes) {
        final int base = changes.size();
        String degradation = addNumberChange(
                handles, before, after, context, changes, "opacity", "cubism.editor-model.deformer-form.opacity");
        degradation = first(
                degradation,
                addColorChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "multiplyColor",
                        "cubism.editor-model.deformer-form.multiply-color"));
        degradation = first(
                degradation,
                addColorChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "screenColor",
                        "cubism.editor-model.deformer-form.screen-color"));
        degradation = first(
                degradation,
                addNumberChange(
                        handles, before, after, context, changes, "angle", "cubism.editor-model.rotation-form.angle"));
        degradation = first(degradation, addOriginChange(handles, before, after, context, changes));
        degradation = first(
                degradation,
                addNumberChange(
                        handles, before, after, context, changes, "scale", "cubism.editor-model.rotation-form.scale"));
        degradation = first(
                degradation,
                addBooleanChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "reflectX",
                        "cubism.editor-model.rotation-form.reflect-x"));
        degradation = first(
                degradation,
                addBooleanChange(
                        handles,
                        before,
                        after,
                        context,
                        changes,
                        "reflectY",
                        "cubism.editor-model.rotation-form.reflect-y"));
        // A rotation deformer's only movable point is its origin: a form pair whose sole change is
        // a moved origin is a proven whole-object translation, not a property edit.
        if (degradation.isEmpty()
                && changes.size() - base == 1
                && changes.get(changes.size() - 1)
                        .property()
                        .filter("origin"::equals)
                        .isPresent()) {
            final HistoryChange origin = changes.remove(changes.size() - 1);
            changes.add(new HistoryChange(
                    HistoryChange.Operation.MOVE,
                    origin.targetIndex(),
                    Optional.of("translation"),
                    origin.before(),
                    origin.after(),
                    context));
        }
        return degradation;
    }

    private static String addOriginChange(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes) {
        final Object beforeX = handles.invoke("cubism.editor-model.rotation-form.origin-x", before);
        final Object beforeY = handles.invoke("cubism.editor-model.rotation-form.origin-y", before);
        final Object afterX = handles.invoke("cubism.editor-model.rotation-form.origin-x", after);
        final Object afterY = handles.invoke("cubism.editor-model.rotation-form.origin-y", after);
        if (!(beforeX instanceof Number bx)
                || !(beforeY instanceof Number by)
                || !(afterX instanceof Number ax)
                || !(afterY instanceof Number ay)
                || !Float.isFinite(bx.floatValue())
                || !Float.isFinite(by.floatValue())
                || !Float.isFinite(ax.floatValue())
                || !Float.isFinite(ay.floatValue())) {
            return "history.value-codec-unavailable";
        }
        if (Float.compare(bx.floatValue(), ax.floatValue()) == 0
                && Float.compare(by.floatValue(), ay.floatValue()) == 0) {
            return "";
        }
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(change(
                "origin", point(bx.floatValue(), by.floatValue()), point(ax.floatValue(), ay.floatValue()), context));
        return "";
    }

    private static String addBooleanChange(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final String alias) {
        final Object beforeValue = handles.invoke(alias, before);
        final Object afterValue = handles.invoke(alias, after);
        if (!(beforeValue instanceof Boolean left) || !(afterValue instanceof Boolean right)) {
            return "history.value-codec-unavailable";
        }
        if (left.booleanValue() == right.booleanValue()) return "";
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(change(property, Boolean.toString(left), Boolean.toString(right), context));
        return "";
    }

    /**
     * Compares the flattened point arrays of two snapshots of one form.
     *
     * <p>When every point pair supports the same delta within float precision, the snapshots prove a pure
     * translation, and the change carries that signed delta as a {@code MOVE}. Any uneven or
     * partial change is a deformation the decoder does not interpret: it stays a bounded-count
     * edit — a point total per side and the number of changed points — and the catalog forbids
     * unbounded coordinate arrays either way.</p>
     */
    private static String addPositionsChange(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String alias,
            final String property) {
        final Object beforeValue = handles.invoke(alias, before);
        final Object afterValue = handles.invoke(alias, after);
        if (!(beforeValue instanceof float[] left)
                || !(afterValue instanceof float[] right)
                || left.length % 2 != 0
                || right.length % 2 != 0) {
            return "history.value-codec-unavailable";
        }
        return comparePointArrays(left, right, context, changes, property);
    }

    private static String addArtPathControlPointsChanges(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes) {
        final ArtPathPointsSnapshot left =
                artPathPointsSnapshot(handles, handles.invoke("cubism.editor-model.art-path-form.positions", before));
        final ArtPathPointsSnapshot right =
                artPathPointsSnapshot(handles, handles.invoke("cubism.editor-model.art-path-form.positions", after));
        if (left == null || right == null) {
            return "history.value-codec-unavailable";
        }
        String degradation = "";
        if (left.positions() == null || right.positions() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    comparePointArrays(left.positions(), right.positions(), context, changes, "controlPointPositions"));
        }
        if (left.widths() == null || right.widths() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedFloatChannel(left.widths(), right.widths(), context, changes, "controlPointWidths"));
        }
        if (left.opacities() == null || right.opacities() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedFloatChannel(
                            left.opacities(), right.opacities(), context, changes, "controlPointOpacities"));
        }
        if (left.colors() == null || right.colors() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedStringChannel(left.colors(), right.colors(), context, changes, "controlPointColors"));
        }
        if (left.corners() == null || right.corners() == null) {
            degradation = first(degradation, "history.value-codec-unavailable");
        } else {
            degradation = first(
                    degradation,
                    compareBoundedBooleanChannel(
                            left.corners(), right.corners(), context, changes, "controlPointCorners"));
        }
        return degradation;
    }

    private static ArtPathPointsSnapshot artPathPointsSnapshot(
            final HistoryDecoderCallSites handles, final Object rawPositions) {
        if (!(rawPositions instanceof List<?> points)) {
            return null;
        }
        final int size = points.size();
        final float[] coordinates = new float[size * POINT_DIMENSIONS];
        final float[] widths = new float[size];
        final float[] opacities = new float[size];
        final String[] colors = new String[size];
        final boolean[] corners = new boolean[size];
        boolean positionsValid = true;
        boolean widthsValid = true;
        boolean opacitiesValid = true;
        boolean colorsValid = true;
        boolean cornersValid = true;

        for (int index = 0; index < size; index++) {
            final Object point = points.get(index);
            if (point == null || !handles.isInstance("cubism.editor-model.art-path-point.class", point)) {
                return null;
            }
            if (positionsValid) {
                final Object curvePos = handles.invoke("cubism.editor-model.art-path-point.curve-position", point);
                final Object vector = curvePos == null
                        ? null
                        : handles.invoke("cubism.editor-model.spline-curve-point.point", curvePos);
                if (vector == null) {
                    positionsValid = false;
                } else {
                    final Object rawX = handles.invoke("cubism.editor-model.vector.x", vector);
                    final Object rawY = handles.invoke("cubism.editor-model.vector.y", vector);
                    if (rawX instanceof Number x && rawY instanceof Number y) {
                        coordinates[index * POINT_DIMENSIONS] = x.floatValue();
                        coordinates[index * POINT_DIMENSIONS + 1] = y.floatValue();
                    } else {
                        positionsValid = false;
                    }
                }
            }
            if (widthsValid) {
                final Object rawWidth = handles.invoke("cubism.editor-model.art-path-point.width", point);
                if (rawWidth instanceof Number w && Float.isFinite(w.floatValue())) {
                    widths[index] = w.floatValue();
                } else {
                    widthsValid = false;
                }
            }
            if (opacitiesValid) {
                final Object rawOpacity = handles.invoke("cubism.editor-model.art-path-point.opacity", point);
                if (rawOpacity instanceof Number o && Float.isFinite(o.floatValue())) {
                    opacities[index] = o.floatValue();
                } else {
                    opacitiesValid = false;
                }
            }
            if (colorsValid) {
                final String rgb = color(handles, handles.invoke("cubism.editor-model.art-path-point.color", point));
                if (rgb.isEmpty()) {
                    colorsValid = false;
                } else {
                    colors[index] = rgb;
                }
            }
            if (cornersValid) {
                final Object rawCorner = handles.invoke("cubism.editor-model.art-path-point.corner", point);
                if (rawCorner instanceof Boolean c) {
                    corners[index] = c.booleanValue();
                } else {
                    cornersValid = false;
                }
            }
        }
        return new ArtPathPointsSnapshot(
                positionsValid ? coordinates : null,
                widthsValid ? widths : null,
                opacitiesValid ? opacities : null,
                colorsValid ? colors : null,
                cornersValid ? corners : null);
    }

    private static String compareBoundedFloatChannel(
            final float[] before,
            final float[] after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length);
        for (int index = 0; index < shared; index++) {
            if (Float.compare(before[index], after[index]) != 0) {
                changed++;
            }
        }
        return addBoundedPointsChange(before.length, after.length, changed, context, changes, property);
    }

    private static String compareBoundedStringChannel(
            final String[] before,
            final String[] after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length);
        for (int index = 0; index < shared; index++) {
            if (!before[index].equals(after[index])) {
                changed++;
            }
        }
        return addBoundedPointsChange(before.length, after.length, changed, context, changes, property);
    }

    private static String compareBoundedBooleanChannel(
            final boolean[] before,
            final boolean[] after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length);
        for (int index = 0; index < shared; index++) {
            if (before[index] != after[index]) {
                changed++;
            }
        }
        return addBoundedPointsChange(before.length, after.length, changed, context, changes, property);
    }

    private static String addBoundedPointsChange(
            final int beforeCount,
            final int afterCount,
            final int changed,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property) {
        if (changed == 0) return "";
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(boundedPointsChange(property, beforeCount, afterCount, changed, context));
        return "";
    }

    private static HistoryChange boundedPointsChange(
            final String property,
            final int beforeCount,
            final int afterCount,
            final int changed,
            final HistoryEditContext context) {
        return change(
                property,
                HistoryVocabulary.encodeValueToken("POINTS_COUNT", Integer.toString(beforeCount)),
                HistoryVocabulary.encodeValueToken(
                        "POINTS_CHANGED", Integer.toString(afterCount), Integer.toString(changed)),
                context);
    }

    private record ArtPathPointsSnapshot(
            float[] positions, float[] widths, float[] opacities, String[] colors, boolean[] corners) {}

    private static String comparePointArrays(
            final float[] left,
            final float[] right,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property) {
        if (!finiteCoordinates(left) || !finiteCoordinates(right) || !finiteDifferences(left, right)) {
            return "history.value-codec-unavailable";
        }
        final int changed = changedPoints(left, right);
        if (changed == 0) return "";
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        final float[] delta = left.length == right.length && changed == left.length / POINT_DIMENSIONS
                ? uniformDelta(left, right)
                : null;
        if (delta != null) {
            changes.add(new HistoryChange(
                    HistoryChange.Operation.MOVE,
                    Optional.of(0),
                    Optional.of("translation"),
                    Optional.empty(),
                    Optional.of(point(delta[0], delta[1])),
                    context));
            return "";
        }
        changes.add(boundedPointsChange(
                property, left.length / POINT_DIMENSIONS, right.length / POINT_DIMENSIONS, changed, context));
        return "";
    }

    private static float[] uniformDelta(final float[] before, final float[] after) {
        final float dx = sharedAxisDelta(before, after, 0);
        final float dy = sharedAxisDelta(before, after, 1);
        if (Float.isNaN(dx) || Float.isNaN(dy) || (dx == 0.0F && dy == 0.0F)) {
            return null;
        }
        return new float[] {dx, dy};
    }

    /** Requires one translation that can round to every stored coordinate on the axis. */
    private static float sharedAxisDelta(final float[] before, final float[] after, final int axis) {
        double lower = Double.NEGATIVE_INFINITY;
        double upper = Double.POSITIVE_INFINITY;
        for (int index = axis; index < before.length; index += POINT_DIMENSIONS) {
            final double delta = (double) after[index] - before[index];
            final double radius = Math.ulp(after[index]) * FLOAT_ROUNDING_RADIUS;
            lower = Math.max(lower, delta - radius);
            upper = Math.min(upper, delta + radius);
            if (lower > upper) {
                return Float.NaN;
            }
        }
        final double first = (double) after[axis] - before[axis];
        return (float) Math.min(Math.max(first, lower), upper);
    }

    private static boolean finiteCoordinates(final float[] values) {
        for (final float value : values) {
            if (!Float.isFinite(value)) return false;
        }
        return true;
    }

    private static boolean finiteDifferences(final float[] before, final float[] after) {
        final int shared = Math.min(before.length, after.length);
        for (int index = 0; index < shared; index++) {
            if (!Float.isFinite(after[index] - before[index])) return false;
        }
        return true;
    }

    private static String point(final float x, final float y) {
        return "(" + Float.toString(x) + "," + Float.toString(y) + ")";
    }

    private static int changedPoints(final float[] before, final float[] after) {
        final int shared = Math.min(before.length, after.length);
        int changed = Math.abs(before.length - after.length) / 2;
        for (int index = 0; index + 1 < shared; index += 2) {
            if (Float.compare(before[index], after[index]) != 0
                    || Float.compare(before[index + 1], after[index + 1]) != 0) {
                changed++;
            }
        }
        return changed;
    }

    private static String addNumberChange(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final String alias) {
        final Object beforeValue = handles.invoke(alias, before);
        final Object afterValue = handles.invoke(alias, after);
        if (!(beforeValue instanceof Number left)
                || !(afterValue instanceof Number right)
                || !Float.isFinite(left.floatValue())
                || !Float.isFinite(right.floatValue())) {
            return "history.value-codec-unavailable";
        }
        if (Float.compare(left.floatValue(), right.floatValue()) == 0) return "";
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(change(property, Float.toString(left.floatValue()), Float.toString(right.floatValue()), context));
        return "";
    }

    private static String addIntegerChange(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final String alias) {
        final Object beforeValue = handles.invoke(alias, before);
        final Object afterValue = handles.invoke(alias, after);
        if (!(beforeValue instanceof Number left) || !(afterValue instanceof Number right)) {
            return "history.value-codec-unavailable";
        }
        if (left.intValue() == right.intValue()) return "";
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(change(property, Integer.toString(left.intValue()), Integer.toString(right.intValue()), context));
        return "";
    }

    private static String addColorChange(
            final HistoryDecoderCallSites handles,
            final Object before,
            final Object after,
            final HistoryEditContext context,
            final List<HistoryChange> changes,
            final String property,
            final String alias) {
        final String beforeValue = color(handles, handles.invoke(alias, before));
        final String afterValue = color(handles, handles.invoke(alias, after));
        if (beforeValue.isEmpty() || afterValue.isEmpty()) return "history.value-codec-unavailable";
        if (beforeValue.equals(afterValue)) return "";
        if (changes.size() >= NativeHistoryDecodeContext.MAX_NODES) {
            return "history.detail.node-or-depth-limit";
        }
        changes.add(change(property, beforeValue, afterValue, context));
        return "";
    }

    private static String color(final HistoryDecoderCallSites handles, final Object color) {
        if (color == null) return "";
        final Object red = handles.floatColorRed != null
                ? handles.floatColorRed.invoke(color)
                : handles.invoke("cubism.editor-model.float-color.red", color);
        final Object green = handles.floatColorGreen != null
                ? handles.floatColorGreen.invoke(color)
                : handles.invoke("cubism.editor-model.float-color.green", color);
        final Object blue = handles.floatColorBlue != null
                ? handles.floatColorBlue.invoke(color)
                : handles.invoke("cubism.editor-model.float-color.blue", color);
        if (!(red instanceof Number r) || !(green instanceof Number g) || !(blue instanceof Number b)) {
            return "";
        }
        final float redValue = r.floatValue();
        final float greenValue = g.floatValue();
        final float blueValue = b.floatValue();
        if (!validChannel(redValue) || !validChannel(greenValue) || !validChannel(blueValue)) return "";
        final String rgb = SemanticHistoryValueCodec.rgb(
                Math.round(redValue * 255.0F), Math.round(greenValue * 255.0F), Math.round(blueValue * 255.0F));
        if (!handles.isFloatColorAlphaAuthorized()) {
            return rgb;
        }
        final Object alpha = handles.floatColorAlpha != null
                ? handles.floatColorAlpha.invoke(color)
                : handles.invoke("cubism.editor-model.float-color.alpha", color);
        if (!(alpha instanceof Number a)) {
            return "";
        }
        final float alphaValue = a.floatValue();
        if (!validChannel(alphaValue)) {
            return "";
        }
        return alphaValue == 1.0F
                ? rgb
                : rgb + String.format(java.util.Locale.ROOT, "%02x", Math.round(alphaValue * 255.0F));
    }

    private static boolean validChannel(final float value) {
        return Float.isFinite(value) && value >= 0.0F && value <= 1.0F;
    }

    private static HistoryChange change(
            final String property, final String before, final String after, final HistoryEditContext context) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                context);
    }

    private static String semanticString(final Object value) {
        if (!(value instanceof String text)) return "";
        final String normalized = text.strip();
        if (normalized.isEmpty()
                || normalized
                        .codePoints()
                        .anyMatch(codePoint -> Character.isISOControl(codePoint) && codePoint != '\t')) {
            return "";
        }
        return normalized
                .codePoints()
                .limit(NativeHistoryDecodeContext.MAX_STRING_LENGTH)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static String first(final String existing, final String candidate) {
        return existing.isEmpty() ? candidate : existing;
    }

    private record ContextProjection(HistoryEditContext context, String degradationCode) {
        static ContextProjection degraded(final String code) {
            return new ContextProjection(
                    new HistoryEditContext(HistoryEditContext.Kind.UNKNOWN, Optional.empty(), List.of()), code);
        }
    }

    private record MorphKeyformContext(ContextProjection projection) {}

    /**
     * Per-source morph-target GUID index built once during a single {@code decodeForms} call.
     *
     * <p>Separates source-level failures from key-level duplicate GUIDs and lazily resolves
     * parameter/key-value metadata only for matched form GUIDs.</p>
     */
    private static final class MorphTargetIndex {
        private static final Object DUPLICATE_MORPH_TARGET = new Object();
        private static final MorphTargetIndex NONE = new MorphTargetIndex(false, Map.of());
        private static final MorphTargetIndex DEGRADED = new MorphTargetIndex(true, Map.of());

        private final boolean sourceDegraded;
        private final Map<String, Object> targetsByGuid;
        private final Map<String, MorphKeyformContext> resolvedByGuid;

        private MorphTargetIndex(final boolean sourceDegraded, final Map<String, Object> targetsByGuid) {
            this.sourceDegraded = sourceDegraded;
            this.targetsByGuid = targetsByGuid;
            this.resolvedByGuid = targetsByGuid.isEmpty() ? Map.of() : new HashMap<>();
        }

        static MorphTargetIndex build(final HistoryDecoderCallSites handles, final Object source) {
            final Object targetSet = handles.morphTargetSet.invoke(source);
            if (targetSet == null) {
                return NONE;
            }
            if (handles.morphTargets == null) {
                return DEGRADED;
            }
            final Object rawTargets = handles.morphTargets.invoke(targetSet);
            if (!(rawTargets instanceof List<?> targets)) {
                return DEGRADED;
            }
            if (targets.isEmpty()) {
                return NONE;
            }
            if (targets.size() > NativeHistoryDecodeContext.MAX_NODES
                    || handles.morphTargetKeyformGuid == null
                    || handles.formGuidValue == null) {
                return DEGRADED;
            }
            final Map<String, Object> byGuid = new HashMap<>(targets.size() * 2);
            for (final Object morphTarget : targets) {
                if (morphTarget == null) {
                    return DEGRADED;
                }
                final Object rawGuid = handles.morphTargetKeyformGuid.invoke(morphTarget);
                if (rawGuid == null) {
                    return DEGRADED;
                }
                final Object guidValue = handles.formGuidValue.invoke(rawGuid);
                final String candidateGuid = semanticString(guidValue);
                if (candidateGuid.isEmpty()) {
                    return DEGRADED;
                }
                byGuid.merge(candidateGuid, morphTarget, (existing, replacement) -> DUPLICATE_MORPH_TARGET);
            }
            return new MorphTargetIndex(false, byGuid);
        }

        ContextProjection resolve(final HistoryDecoderCallSites handles, final String formId) {
            if (sourceDegraded) {
                return ContextProjection.degraded("history.form-scope-unresolved");
            }
            final Object matched = targetsByGuid.get(formId);
            if (matched == null) {
                return null;
            }
            if (matched == DUPLICATE_MORPH_TARGET) {
                return ContextProjection.degraded("history.form-scope-unresolved");
            }
            final MorphKeyformContext cached = resolvedByGuid.get(formId);
            if (cached != null) {
                return cached.projection();
            }
            final ContextProjection resolved = resolveMatchedMorphTarget(handles, matched, formId);
            resolvedByGuid.put(formId, new MorphKeyformContext(resolved));
            return resolved;
        }
    }
}
