package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Module-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.history.decoder}.
 *
 * <p>Prebinds hot-path verified method, field, and class-check handles once at construction inside
 * a {@link VerifiedCallSiteBundle}, while preserving lazy host-class loading for unmatched Swing
 * Tier-2 catalog decoders and releasing all bound handles on {@link #close()}.</p>
 */
final class HistoryDecoderCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private record ActiveScope(VerifiedMemberResolver resolver, HistoryDecoderCallSites handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final WeakReference<VerifiedMemberResolver> resolverRef;
    private final VerifiedCallSiteBundle bundle;
    private final ListUndoDecoder.FormFamily[] authorizedFormFamilies;
    private final boolean floatColorAlphaAuthorized;
    private final boolean morphKeyformContextAuthorized;
    private final Map<String, String> exactOwnerBinaryNames;
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> catalogMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> catalogStaticMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> catalogFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> catalogStaticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedClassCheck> catalogClasses = new ConcurrentHashMap<>();
    final VerifiedClassCheck keyOnParameterClass;
    final VerifiedClassCheck keyformAccessKeyClass;
    final VerifiedClassCheck keyformOnGridClass;
    private final VerifiedClassCheck artPathPointClass;
    final VerifiedClassCheck keyformBindingClass;
    private final VerifiedClassCheck modelingMeshPointClass;
    final VerifiedClassCheck parameterBookmarkCarrierTrackSetClass;
    final VerifiedClassCheck parameterBookmarkLabelSetClass;
    final VerifiedClassCheck parameterBookmarkLabelClass;
    private final VerifiedClassCheck partSourceClass;
    final VerifiedClassCheck liveTrackModelClass;
    private final VerifiedMethodCallSite entryPresentationName;
    final VerifiedMethodCallSite formGuid;
    final VerifiedMethodCallSite keyOnParameterBinding;
    final VerifiedMethodCallSite keyOnParameterValue;
    final VerifiedMethodCallSite keyformAccessKeyCoordinates;
    final VerifiedMethodCallSite keyformBindingParameter;
    final VerifiedMethodCallSite keyformGridFormsForGuid;
    final VerifiedMethodCallSite keyformOnGridAccessKey;
    final VerifiedMethodCallSite listRedo;
    final VerifiedMethodCallSite listTarget;
    final VerifiedMethodCallSite listUndo;
    final VerifiedMethodCallSite aliasFormOpacity;
    final VerifiedMethodCallSite artMeshFormPositions;
    private final VerifiedMethodCallSite artPathBrushGuid;
    private final VerifiedMethodCallSite artPathBrushId;
    private final VerifiedMethodCallSite artPathBrushName;
    private final VerifiedMethodCallSite artPathFormPositions;
    private final VerifiedMethodCallSite artPathPointColor;
    private final VerifiedMethodCallSite artPathPointCorner;
    private final VerifiedMethodCallSite artPathPointCurvePosition;
    private final VerifiedMethodCallSite artPathPointOpacity;
    private final VerifiedMethodCallSite artPathPointWidth;
    private final VerifiedMethodCallSite colorBlue;
    private final VerifiedMethodCallSite colorGreen;
    private final VerifiedMethodCallSite colorRed;
    final VerifiedMethodCallSite deformerFormOpacity;
    private final VerifiedMethodCallSite drawableFormDrawOrder;
    final VerifiedMethodCallSite drawableFormOpacity;
    private final VerifiedMethodCallSite editableMeshMeshGuid;
    final VerifiedMethodCallSite formEditApply;
    final VerifiedMethodCallSite formEditFlatten;
    final VerifiedMethodCallSite formEditLocal;
    final VerifiedMethodCallSite floatColorAlpha;
    final VerifiedMethodCallSite floatColorBlue;
    final VerifiedMethodCallSite floatColorGreen;
    final VerifiedMethodCallSite floatColorRed;
    final VerifiedMethodCallSite formGuidValue;
    final VerifiedMethodCallSite glueFormIntensity;
    final VerifiedMethodCallSite guidValue;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite keyformGridBindings;
    private final VerifiedMethodCallSite labelColorColor;
    private final VerifiedMethodCallSite modelingMeshPointIndex;
    final VerifiedMethodCallSite morphTargets;
    final VerifiedMethodCallSite morphTargetKeyValue;
    final VerifiedMethodCallSite morphTargetKeyformGuid;
    private final VerifiedMethodCallSite morphTargetOwner;
    final VerifiedMethodCallSite morphTargetParameterSource;
    final VerifiedMethodCallSite parameterBookmarkCarrierTrackSetAllKeyObjects;
    final VerifiedMethodCallSite parameterBookmarkCarrierTrackSetSortedTrack;
    final VerifiedMethodCallSite parameterBookmarkLabelSetLabels;
    final VerifiedMethodCallSite parameterBookmarkLabelSetOwner;
    final VerifiedMethodCallSite parameterBookmarkLabelCanvasPosition;
    final VerifiedMethodCallSite parameterBookmarkLabelOwnerTrackGuid;
    final VerifiedMethodCallSite parameterBookmarkLabelParamIds;
    final VerifiedMethodCallSite parameterBookmarkLabelTitle;
    final VerifiedMethodCallSite parameterBookmarkLabelTrackPosition;
    final VerifiedMethodCallSite parameterBookmarkLabelViewPosition;
    final VerifiedMethodCallSite parameterBookmarkLabelWindowPosition;
    final VerifiedMethodCallSite controllableSourceId;
    final VerifiedMethodCallSite controllableSourceLocalName;
    private final VerifiedMethodCallSite parameterControllableSourceLocked;
    private final VerifiedMethodCallSite parameterControllableSourceVisible;
    final VerifiedMethodCallSite keyformGrid;
    final VerifiedMethodCallSite morphTargetSet;
    private final VerifiedMethodCallSite parameterGroupId;
    private final VerifiedMethodCallSite parameterGroupLabelColor;
    private final VerifiedMethodCallSite parameterGroupName;
    final VerifiedMethodCallSite parameterSourceId;
    final VerifiedMethodCallSite parameterSourceName;
    final VerifiedMethodCallSite parameterSourceParamType;
    final VerifiedMethodCallSite partFormOpacity;
    final VerifiedMethodCallSite partIdValue;
    final VerifiedMethodCallSite partSourceId;
    private final VerifiedMethodCallSite pointSelectorSelectedPoints;
    final VerifiedMethodCallSite pointX;
    final VerifiedMethodCallSite pointY;
    final VerifiedMethodCallSite rotationFormAngle;
    final VerifiedMethodCallSite rotationFormOriginX;
    final VerifiedMethodCallSite rotationFormOriginY;
    final VerifiedMethodCallSite rotationFormReflectX;
    final VerifiedMethodCallSite rotationFormReflectY;
    final VerifiedMethodCallSite rotationFormScale;
    private final VerifiedMethodCallSite splineCurvePointPoint;
    final VerifiedMethodCallSite liveTrackFormEdit;
    final VerifiedMethodCallSite trackSourceGuid;
    final VerifiedMethodCallSite vectorX;
    final VerifiedMethodCallSite vectorY;
    final VerifiedMethodCallSite warpFormPositions;

    private HistoryDecoderCallSites(
            final VerifiedCallSiteBundle bundle,
            final VerifiedMemberResolver resolver,
            final ListUndoDecoder.FormFamily[] authorizedFormFamilies,
            final boolean floatColorAlphaAuthorized,
            final boolean morphKeyformContextAuthorized) {
        this.resolverRef = new WeakReference<>(resolver);
        this.bundle = bundle;
        this.authorizedFormFamilies = authorizedFormFamilies;
        this.floatColorAlphaAuthorized = floatColorAlphaAuthorized;
        this.morphKeyformContextAuthorized = morphKeyformContextAuthorized;
        final Map<String, String> ownerBinaryNames = new HashMap<>();
        for (final StaticSelector selector : resolver.verifiedSelectors()) {
            if (selector.kind() == StaticSelector.Kind.CLASS) {
                ownerBinaryNames.put(
                        selector.alias(), selector.ownerInternalName().replace('/', '.'));
            }
        }
        this.exactOwnerBinaryNames = Map.copyOf(ownerBinaryNames);
        this.keyOnParameterClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-history.semantic.key-on-parameter.class"));
        this.keyformAccessKeyClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-history.semantic.keyform-access-key.class"));
        this.keyformOnGridClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-history.semantic.keyform-on-grid.class"));
        this.artPathPointClass = bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.art-path-point.class"));
        this.keyformBindingClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.keyform-binding.class"));
        this.modelingMeshPointClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.modeling-mesh-point.class"));
        this.parameterBookmarkCarrierTrackSetClass = bindSafe(
                () -> bundle.bindClassOptional("cubism.editor-model.parameter-bookmark-carrier-track-set.class"));
        this.parameterBookmarkLabelSetClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.parameter-bookmark-label-set.class"));
        this.parameterBookmarkLabelClass =
                bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.parameter-bookmark-label.class"));
        this.partSourceClass = bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.part-source.class"));
        this.liveTrackModelClass = bindSafe(() -> bundle.bindClassOptional("cubism.editor-model.track-model.class"));
        this.entryPresentationName =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.entry.presentation-name"));
        this.formGuid = bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.form.guid"));
        this.keyOnParameterBinding =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.key-on-parameter.binding"));
        this.keyOnParameterValue =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.key-on-parameter.value"));
        this.keyformAccessKeyCoordinates =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.keyform-access-key.coordinates"));
        this.keyformBindingParameter =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.keyform-binding.parameter"));
        this.keyformGridFormsForGuid =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.keyform-grid.forms-for-guid"));
        this.keyformOnGridAccessKey =
                bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.keyform-on-grid.access-key"));
        this.listRedo = bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.list.redo"));
        this.listTarget = bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.list.target"));
        this.listUndo = bindSafe(() -> bundle.bindOptional("cubism.editor-history.semantic.list.undo"));
        this.aliasFormOpacity = bindSafe(() -> bundle.bindOptional("cubism.editor-model.alias-form.opacity"));
        this.artMeshFormPositions = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-mesh-form.positions"));
        this.artPathBrushGuid = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-brush.guid"));
        this.artPathBrushId = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-brush.id"));
        this.artPathBrushName = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-brush.name"));
        this.artPathFormPositions = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-form.positions"));
        this.artPathPointColor = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-point.color"));
        this.artPathPointCorner = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-point.corner"));
        this.artPathPointCurvePosition =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-point.curve-position"));
        this.artPathPointOpacity = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-point.opacity"));
        this.artPathPointWidth = bindSafe(() -> bundle.bindOptional("cubism.editor-model.art-path-point.width"));
        this.colorBlue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.color.blue"));
        this.colorGreen = bindSafe(() -> bundle.bindOptional("cubism.editor-model.color.green"));
        this.colorRed = bindSafe(() -> bundle.bindOptional("cubism.editor-model.color.red"));
        this.deformerFormOpacity = bindSafe(() -> bundle.bindOptional("cubism.editor-model.deformer-form.opacity"));
        this.drawableFormDrawOrder =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.drawable-form.draw-order"));
        this.drawableFormOpacity = bindSafe(() -> bundle.bindOptional("cubism.editor-model.drawable-form.opacity"));
        this.editableMeshMeshGuid = bindSafe(() -> bundle.bindOptional("cubism.editor-model.editable-mesh.mesh-guid"));
        this.formEditApply =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.effect-form-edit.apply-edit-result"));
        this.formEditFlatten = bindSafe(() -> bundle.bindOptional("cubism.editor-model.effect-form-edit.flatten-view"));
        this.formEditLocal =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.effect-form-edit.local-form-animation"));
        this.floatColorAlpha = bindSafe(() -> bundle.bindOptional("cubism.editor-model.float-color.alpha"));
        this.floatColorBlue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.float-color.blue"));
        this.floatColorGreen = bindSafe(() -> bundle.bindOptional("cubism.editor-model.float-color.green"));
        this.floatColorRed = bindSafe(() -> bundle.bindOptional("cubism.editor-model.float-color.red"));
        this.formGuidValue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.form-guid.value"));
        this.glueFormIntensity = bindSafe(() -> bundle.bindOptional("cubism.editor-model.glue-form.intensity"));
        this.guidValue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.guid.value"));
        this.idValue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.id.value"));
        this.keyformGridBindings = bindSafe(() -> bundle.bindOptional("cubism.editor-model.keyform-grid.bindings"));
        this.labelColorColor = bindSafe(() -> bundle.bindOptional("cubism.editor-model.label-color.color"));
        this.modelingMeshPointIndex =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.modeling-mesh-point.index"));
        this.morphTargets = bindSafe(() -> bundle.bindOptional("cubism.editor-model.morph-target-set.morph-targets"));
        this.morphTargetKeyValue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.morph-target.key-value"));
        this.morphTargetKeyformGuid =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.morph-target.keyform-guid"));
        this.morphTargetOwner = bindSafe(() -> bundle.bindOptional("cubism.editor-model.morph-target.owner"));
        this.morphTargetParameterSource =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.morph-target.parameter-source"));
        this.parameterBookmarkCarrierTrackSetAllKeyObjects = bindSafe(
                () -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects"));
        this.parameterBookmarkCarrierTrackSetSortedTrack = bindSafe(
                () -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track"));
        this.parameterBookmarkLabelSetLabels =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label-set.labels"));
        this.parameterBookmarkLabelSetOwner =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label-set.owner"));
        this.parameterBookmarkLabelCanvasPosition =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.canvas-position"));
        this.parameterBookmarkLabelOwnerTrackGuid =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.owner-track-guid"));
        this.parameterBookmarkLabelParamIds =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.param-ids"));
        this.parameterBookmarkLabelTitle =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.title"));
        this.parameterBookmarkLabelTrackPosition =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.track-position"));
        this.parameterBookmarkLabelViewPosition =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.view-position"));
        this.parameterBookmarkLabelWindowPosition =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-bookmark-label.window-position"));
        this.controllableSourceId =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-controllable-source.id"));
        this.controllableSourceLocalName =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-controllable-source.local-name"));
        this.parameterControllableSourceLocked =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-controllable-source.locked"));
        this.parameterControllableSourceVisible =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-controllable-source.visible"));
        this.keyformGrid =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-controllable.keyform-grid"));
        this.morphTargetSet =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-controllable.morph-target-set"));
        this.parameterGroupId = bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-group.id"));
        this.parameterGroupLabelColor =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-group.label-color"));
        this.parameterGroupName = bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-group.name"));
        this.parameterSourceId = bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-source.id"));
        this.parameterSourceName = bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-source.name"));
        this.parameterSourceParamType =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.parameter-source.param-type"));
        this.partFormOpacity = bindSafe(() -> bundle.bindOptional("cubism.editor-model.part-form.opacity"));
        this.partIdValue = bindSafe(() -> bundle.bindOptional("cubism.editor-model.part-id.value"));
        this.partSourceId = bindSafe(() -> bundle.bindOptional("cubism.editor-model.part-source.id"));
        this.pointSelectorSelectedPoints =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.point-selector.selected-points"));
        this.pointX = bindSafe(() -> bundle.bindOptional("cubism.editor-model.point.x"));
        this.pointY = bindSafe(() -> bundle.bindOptional("cubism.editor-model.point.y"));
        this.rotationFormAngle = bindSafe(() -> bundle.bindOptional("cubism.editor-model.rotation-form.angle"));
        this.rotationFormOriginX = bindSafe(() -> bundle.bindOptional("cubism.editor-model.rotation-form.origin-x"));
        this.rotationFormOriginY = bindSafe(() -> bundle.bindOptional("cubism.editor-model.rotation-form.origin-y"));
        this.rotationFormReflectX = bindSafe(() -> bundle.bindOptional("cubism.editor-model.rotation-form.reflect-x"));
        this.rotationFormReflectY = bindSafe(() -> bundle.bindOptional("cubism.editor-model.rotation-form.reflect-y"));
        this.rotationFormScale = bindSafe(() -> bundle.bindOptional("cubism.editor-model.rotation-form.scale"));
        this.splineCurvePointPoint =
                bindSafe(() -> bundle.bindOptional("cubism.editor-model.spline-curve-point.point"));
        this.liveTrackFormEdit = bindSafe(() -> bundle.bindOptional("cubism.editor-model.track-model.form-edit"));
        this.trackSourceGuid = bindSafe(() -> bundle.bindOptional("cubism.editor-model.track-source.guid"));
        this.vectorX = bindSafe(() -> bundle.bindOptional("cubism.editor-model.vector.x"));
        this.vectorY = bindSafe(() -> bundle.bindOptional("cubism.editor-model.vector.y"));
        this.warpFormPositions = bindSafe(() -> bundle.bindOptional("cubism.editor-model.warp-form.positions"));
    }

    private static <T> T bindSafe(final java.util.function.Supplier<T> binder) {
        try {
            return binder.get();
        } catch (final TypeNotPresentException | LinkageError unavailable) {
            return null;
        }
    }

    static HistoryDecoderCallSites open(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final List<ListUndoDecoder.FormFamily> authorized = new ArrayList<>();
        for (final ListUndoDecoder.FormFamily family : ListUndoDecoder.FormFamily.values()) {
            if (NativeHistoryDecoderRegistry.authorized(resolver, family.requiredAliases())) {
                authorized.add(family);
            }
        }
        final boolean floatColorAlphaAuthorized =
                NativeHistoryDecoderRegistry.authorized(resolver, Set.of("cubism.editor-model.float-color.alpha"));
        final boolean morphKeyformContextAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.MORPH_KEYFORM_CONTEXT_ALIASES);
        final ListUndoDecoder.FormFamily[] authorizedArray = authorized.toArray(new ListUndoDecoder.FormFamily[0]);
        return VerifiedCallSiteBundle.build(
                resolver,
                bundle -> new HistoryDecoderCallSites(
                        bundle, resolver, authorizedArray, floatColorAlphaAuthorized, morphKeyformContextAuthorized));
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final Function<HistoryDecoderCallSites, T> action) {
        final ActiveScope previous = ACTIVE_SCOPE.get();
        ACTIVE_SCOPE.set(new ActiveScope(resolver, handles));
        try {
            return action.apply(handles);
        } finally {
            if (previous == null) {
                ACTIVE_SCOPE.remove();
            } else {
                ACTIVE_SCOPE.set(previous);
            }
        }
    }

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<HistoryDecoderCallSites, T> action) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return action.apply(active.handles());
        }
        try (HistoryDecoderCallSites transientHandles = open(resolver)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }

    static HistoryDecoderCallSites current(final VerifiedMemberResolver resolver) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return active.handles();
        }
        return null;
    }

    static HistoryDecoderCallSites currentOrOpen(final VerifiedMemberResolver resolver) {
        final HistoryDecoderCallSites active = current(resolver);
        return active != null ? active : open(resolver);
    }

    boolean isClosed() {
        return bundle.isClosed();
    }

    @Override
    public void close() {
        bundle.close();
        resolverRef.clear();
        catalogMethods.clear();
        catalogStaticMethods.clear();
        catalogFields.clear();
        catalogStaticFields.clear();
        catalogClasses.clear();
    }

    ListUndoDecoder.FormFamily[] authorizedFormFamilies() {
        return authorizedFormFamilies;
    }

    boolean isFormFamilyAuthorized(final ListUndoDecoder.FormFamily family) {
        for (final ListUndoDecoder.FormFamily authorized : authorizedFormFamilies) {
            if (authorized == family) {
                return true;
            }
        }
        return false;
    }

    boolean isFormFamilyExactInstance(final ListUndoDecoder.FormFamily family, final Object value) {
        return isExactClass(family.classAlias(), value);
    }

    Object invokeFormFamilySource(final ListUndoDecoder.FormFamily family, final Object form) {
        return methodByAlias(family.sourceAlias()).invoke(form);
    }

    boolean isFloatColorAlphaAuthorized() {
        return floatColorAlphaAuthorized;
    }

    boolean isMorphKeyformContextAuthorized() {
        return morphKeyformContextAuthorized;
    }

    boolean hasMethod(final String alias) {
        if (bundle.isClosed()) {
            return false;
        }
        if (catalogMethods.containsKey(alias)) {
            return true;
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        return resolver != null && resolver.hasAlias(alias);
    }

    boolean isExactClass(final String alias, final Object value) {
        if (bundle.isClosed()) {
            throw missing(alias);
        }
        if (value == null) {
            return false;
        }
        final String expectedBinaryName = exactOwnerBinaryNames.get(alias);
        if (expectedBinaryName == null) {
            throw missing(alias);
        }
        if (!expectedBinaryName.equals(value.getClass().getName())) {
            return false;
        }
        return classCheck(alias).isExactInstance(value);
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        final VerifiedMethodCallSite existing = catalogMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bind(key)));
    }

    VerifiedMethodCallSite staticMethodByAlias(final String alias) {
        final VerifiedMethodCallSite existing = catalogStaticMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogStaticMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bindStatic(key)));
    }

    VerifiedFieldHandle fieldByAlias(final String alias) {
        final VerifiedFieldHandle existing = catalogFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindField(key)));
    }

    VerifiedFieldHandle staticFieldByAlias(final String alias) {
        final VerifiedFieldHandle existing = catalogStaticFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogStaticFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindStaticField(key)));
    }

    VerifiedClassCheck classCheck(final String alias) {
        final VerifiedClassCheck existing = catalogClasses.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogClasses.computeIfAbsent(alias, key -> bundle.register(resolver.bindClass(key)));
    }

    VerifiedMethodCallSite requireMethod(final String alias) {
        return methodByAlias(alias);
    }

    VerifiedClassCheck requireClassCheck(final String alias) {
        return classCheck(alias);
    }

    VerifiedClassCheck addRemoveClass() {
        return classCheck("cubism.editor-history.semantic.add-remove.class");
    }

    VerifiedClassCheck artMeshSelectionClass() {
        return classCheck("cubism.editor-history.semantic.art-mesh-selection.class");
    }

    VerifiedClassCheck keyOnParameterClass() {
        return require(keyOnParameterClass, "cubism.editor-history.semantic.key-on-parameter.class");
    }

    VerifiedClassCheck keyformAccessKeyClass() {
        return require(keyformAccessKeyClass, "cubism.editor-history.semantic.keyform-access-key.class");
    }

    VerifiedClassCheck keyformOnGridClass() {
        return require(keyformOnGridClass, "cubism.editor-history.semantic.keyform-on-grid.class");
    }

    VerifiedClassCheck undoableClass() {
        return classCheck("cubism.editor-history.semantic.undoable.class");
    }

    VerifiedClassCheck artPathPointClass() {
        return require(artPathPointClass, "cubism.editor-model.art-path-point.class");
    }

    VerifiedClassCheck keyformBindingClass() {
        return require(keyformBindingClass, "cubism.editor-model.keyform-binding.class");
    }

    VerifiedClassCheck modelingMeshPointClass() {
        return require(modelingMeshPointClass, "cubism.editor-model.modeling-mesh-point.class");
    }

    VerifiedClassCheck parameterBookmarkCarrierTrackSetClass() {
        return require(
                parameterBookmarkCarrierTrackSetClass,
                "cubism.editor-model.parameter-bookmark-carrier-track-set.class");
    }

    VerifiedClassCheck parameterBookmarkLabelSetClass() {
        return require(parameterBookmarkLabelSetClass, "cubism.editor-model.parameter-bookmark-label-set.class");
    }

    VerifiedClassCheck parameterBookmarkLabelClass() {
        return require(parameterBookmarkLabelClass, "cubism.editor-model.parameter-bookmark-label.class");
    }

    VerifiedClassCheck partSourceClass() {
        return require(partSourceClass, "cubism.editor-model.part-source.class");
    }

    VerifiedClassCheck liveTrackModelClass() {
        return require(liveTrackModelClass, "cubism.editor-model.track-model.class");
    }

    VerifiedFieldHandle paramCtrlElementElementField() {
        return fieldByAlias("cubism.editor-history.semantic.param-ctrl-element.element");
    }

    VerifiedFieldHandle selectionSnapshotCopyField() {
        return fieldByAlias("cubism.editor-history.semantic.selection-snapshot.copy");
    }

    VerifiedMethodCallSite entryPresentationName() {
        return require(entryPresentationName, "cubism.editor-history.entry.presentation-name");
    }

    VerifiedMethodCallSite addRemoveIndex() {
        return methodByAlias("cubism.editor-history.semantic.add-remove.index");
    }

    VerifiedMethodCallSite addRemoveIsAdd() {
        return methodByAlias("cubism.editor-history.semantic.add-remove.is-add");
    }

    VerifiedMethodCallSite addRemoveOwner() {
        return methodByAlias("cubism.editor-history.semantic.add-remove.owner");
    }

    VerifiedMethodCallSite artMeshSelectionPointSelector() {
        return methodByAlias("cubism.editor-history.semantic.art-mesh-selection.point-selector");
    }

    VerifiedMethodCallSite artMeshSelectionSource() {
        return methodByAlias("cubism.editor-history.semantic.art-mesh-selection.source");
    }

    VerifiedMethodCallSite artPathBrushAddRemoveBrush() {
        return methodByAlias("cubism.editor-history.semantic.art-path-brush-add-remove.brush");
    }

    VerifiedMethodCallSite artPathBrushAddRemoveIsAdd() {
        return methodByAlias("cubism.editor-history.semantic.art-path-brush-add-remove.is-add");
    }

    VerifiedMethodCallSite atlasUpdateAfter() {
        return methodByAlias("cubism.editor-history.semantic.atlas-update.after");
    }

    VerifiedMethodCallSite atlasUpdateBefore() {
        return methodByAlias("cubism.editor-history.semantic.atlas-update.before");
    }

    VerifiedMethodCallSite autoFaceSliderAfter() {
        return methodByAlias("cubism.editor-history.semantic.auto-face-slider.after");
    }

    VerifiedMethodCallSite autoFaceSliderBefore() {
        return methodByAlias("cubism.editor-history.semantic.auto-face-slider.before");
    }

    VerifiedMethodCallSite autoFaceSliderObj() {
        return methodByAlias("cubism.editor-history.semantic.auto-face-slider.obj");
    }

    VerifiedMethodCallSite autoFaceSliderControl() {
        return methodByAlias("cubism.editor-history.semantic.auto-face-slider.slider");
    }

    VerifiedMethodCallSite autoFaceSliderValue() {
        return methodByAlias("cubism.editor-history.semantic.auto-face-slider.slider-value");
    }

    VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return methodByAlias("cubism.editor-model.parameter-controllable-source.extensions");
    }

    VerifiedClassCheck deformerOriginalShapeExtensionClass() {
        return classCheck("cubism.editor-history.semantic.deformer-original-shape.extension-class");
    }

    VerifiedMethodCallSite deformerOriginalShapeExtensionOriginalShape() {
        return methodByAlias("cubism.editor-history.semantic.deformer-original-shape.extension-original-shape");
    }

    VerifiedMethodCallSite editorExtensionAddRemoveExtension() {
        return methodByAlias("cubism.editor-history.semantic.editor-extension-add-remove.extension");
    }

    VerifiedMethodCallSite editorExtensionAddRemoveIsAdd() {
        return methodByAlias("cubism.editor-history.semantic.editor-extension-add-remove.is-add");
    }

    VerifiedMethodCallSite entryPostSelection() {
        return methodByAlias("cubism.editor-history.semantic.entry.post-selection");
    }

    VerifiedMethodCallSite entryPreSelection() {
        return methodByAlias("cubism.editor-history.semantic.entry.pre-selection");
    }

    VerifiedMethodCallSite formAnimationSelectedGuids() {
        return methodByAlias("cubism.editor-history.semantic.form-animation.selected-guids");
    }

    VerifiedMethodCallSite formAnimationSelectedObjects() {
        return methodByAlias("cubism.editor-history.semantic.form-animation.selected-objects");
    }

    VerifiedMethodCallSite formGuid() {
        return require(formGuid, "cubism.editor-history.semantic.form.guid");
    }

    VerifiedMethodCallSite groupCount() {
        return methodByAlias("cubism.editor-history.semantic.group.count");
    }

    VerifiedMethodCallSite groupEdits() {
        return methodByAlias("cubism.editor-history.semantic.group.edits");
    }

    VerifiedMethodCallSite keyOnParameterBinding() {
        return require(keyOnParameterBinding, "cubism.editor-history.semantic.key-on-parameter.binding");
    }

    VerifiedMethodCallSite keyOnParameterValue() {
        return require(keyOnParameterValue, "cubism.editor-history.semantic.key-on-parameter.value");
    }

    VerifiedMethodCallSite keyformAccessKeyCoordinates() {
        return require(keyformAccessKeyCoordinates, "cubism.editor-history.semantic.keyform-access-key.coordinates");
    }

    VerifiedMethodCallSite keyformBindingParameter() {
        return require(keyformBindingParameter, "cubism.editor-history.semantic.keyform-binding.parameter");
    }

    VerifiedMethodCallSite keyformGridUndoAfter() {
        return methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.after");
    }

    VerifiedMethodCallSite keyformGridUndoBefore() {
        return methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.before");
    }

    VerifiedMethodCallSite keyformGridUndoTarget() {
        return methodByAlias("cubism.editor-history.semantic.keyform-grid-undo.target");
    }

    VerifiedMethodCallSite keyformGridFormsForGuid() {
        return require(keyformGridFormsForGuid, "cubism.editor-history.semantic.keyform-grid.forms-for-guid");
    }

    VerifiedMethodCallSite keyformOnGridAccessKey() {
        return require(keyformOnGridAccessKey, "cubism.editor-history.semantic.keyform-on-grid.access-key");
    }

    VerifiedMethodCallSite listRedo() {
        return require(listRedo, "cubism.editor-history.semantic.list.redo");
    }

    VerifiedMethodCallSite listTarget() {
        return require(listTarget, "cubism.editor-history.semantic.list.target");
    }

    VerifiedMethodCallSite listUndo() {
        return require(listUndo, "cubism.editor-history.semantic.list.undo");
    }

    VerifiedMethodCallSite morphTargetAddIsAdd() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-add.is-add");
    }

    VerifiedMethodCallSite morphTargetAddObj() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-add.obj");
    }

    VerifiedMethodCallSite morphTargetBaseParamNewEntries() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-base-param.new-entries");
    }

    VerifiedMethodCallSite morphTargetBaseParamOldEntries() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-base-param.old-entries");
    }

    VerifiedMethodCallSite morphTargetParamMorphTarget() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-param.morph-target");
    }

    VerifiedMethodCallSite morphTargetParamNewValue() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-param.new-value");
    }

    VerifiedMethodCallSite morphTargetParamOldValue() {
        return methodByAlias("cubism.editor-history.semantic.morph-target-param.old-value");
    }

    VerifiedMethodCallSite paramCtrlElementGetGuid() {
        return methodByAlias("cubism.editor-history.semantic.param-ctrl-element.get-guid");
    }

    VerifiedMethodCallSite paramCtrlElementIsAdd() {
        return methodByAlias("cubism.editor-history.semantic.param-ctrl-element.is-add");
    }

    VerifiedMethodCallSite propertyName() {
        return methodByAlias("cubism.editor-history.semantic.property.name");
    }

    VerifiedMethodCallSite propertyObject() {
        return methodByAlias("cubism.editor-history.semantic.property.object");
    }

    VerifiedMethodCallSite propertyPost() {
        return methodByAlias("cubism.editor-history.semantic.property.post");
    }

    VerifiedMethodCallSite propertyPrevious() {
        return methodByAlias("cubism.editor-history.semantic.property.previous");
    }

    VerifiedMethodCallSite simpleRedo() {
        return methodByAlias("cubism.editor-history.semantic.simple.redo");
    }

    VerifiedMethodCallSite simpleTarget() {
        return methodByAlias("cubism.editor-history.semantic.simple.target");
    }

    VerifiedMethodCallSite simpleUndo() {
        return methodByAlias("cubism.editor-history.semantic.simple.undo");
    }

    VerifiedMethodCallSite aliasFormOpacity() {
        return require(aliasFormOpacity, "cubism.editor-model.alias-form.opacity");
    }

    VerifiedMethodCallSite artMeshFormPositions() {
        return require(artMeshFormPositions, "cubism.editor-model.art-mesh-form.positions");
    }

    VerifiedMethodCallSite artPathBrushGuid() {
        return require(artPathBrushGuid, "cubism.editor-model.art-path-brush.guid");
    }

    VerifiedMethodCallSite artPathBrushId() {
        return require(artPathBrushId, "cubism.editor-model.art-path-brush.id");
    }

    VerifiedMethodCallSite artPathBrushName() {
        return require(artPathBrushName, "cubism.editor-model.art-path-brush.name");
    }

    VerifiedMethodCallSite artPathFormPositions() {
        return require(artPathFormPositions, "cubism.editor-model.art-path-form.positions");
    }

    VerifiedMethodCallSite artPathPointColor() {
        return require(artPathPointColor, "cubism.editor-model.art-path-point.color");
    }

    VerifiedMethodCallSite artPathPointCorner() {
        return require(artPathPointCorner, "cubism.editor-model.art-path-point.corner");
    }

    VerifiedMethodCallSite artPathPointCurvePosition() {
        return require(artPathPointCurvePosition, "cubism.editor-model.art-path-point.curve-position");
    }

    VerifiedMethodCallSite artPathPointOpacity() {
        return require(artPathPointOpacity, "cubism.editor-model.art-path-point.opacity");
    }

    VerifiedMethodCallSite artPathPointWidth() {
        return require(artPathPointWidth, "cubism.editor-model.art-path-point.width");
    }

    VerifiedMethodCallSite colorBlue() {
        return require(colorBlue, "cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorGreen() {
        return require(colorGreen, "cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorRed() {
        return require(colorRed, "cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite deformerFormOpacity() {
        return require(deformerFormOpacity, "cubism.editor-model.deformer-form.opacity");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return require(drawableFormDrawOrder, "cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return require(drawableFormOpacity, "cubism.editor-model.drawable-form.opacity");
    }

    VerifiedMethodCallSite editableMeshMeshGuid() {
        return require(editableMeshMeshGuid, "cubism.editor-model.editable-mesh.mesh-guid");
    }

    VerifiedMethodCallSite formEditApply() {
        return require(formEditApply, "cubism.editor-model.effect-form-edit.apply-edit-result");
    }

    VerifiedMethodCallSite formEditFlatten() {
        return require(formEditFlatten, "cubism.editor-model.effect-form-edit.flatten-view");
    }

    VerifiedMethodCallSite formEditLocal() {
        return require(formEditLocal, "cubism.editor-model.effect-form-edit.local-form-animation");
    }

    VerifiedMethodCallSite floatColorAlpha() {
        return require(floatColorAlpha, "cubism.editor-model.float-color.alpha");
    }

    VerifiedMethodCallSite floatColorBlue() {
        return require(floatColorBlue, "cubism.editor-model.float-color.blue");
    }

    VerifiedMethodCallSite floatColorGreen() {
        return require(floatColorGreen, "cubism.editor-model.float-color.green");
    }

    VerifiedMethodCallSite floatColorRed() {
        return require(floatColorRed, "cubism.editor-model.float-color.red");
    }

    VerifiedMethodCallSite formGuidValue() {
        return require(formGuidValue, "cubism.editor-model.form-guid.value");
    }

    VerifiedMethodCallSite glueFormIntensity() {
        return require(glueFormIntensity, "cubism.editor-model.glue-form.intensity");
    }

    VerifiedMethodCallSite guidValue() {
        return require(guidValue, "cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite idValue() {
        return require(idValue, "cubism.editor-model.id.value");
    }

    VerifiedMethodCallSite keyformGridBindings() {
        return require(keyformGridBindings, "cubism.editor-model.keyform-grid.bindings");
    }

    VerifiedMethodCallSite labelColorColor() {
        return require(labelColorColor, "cubism.editor-model.label-color.color");
    }

    VerifiedMethodCallSite modelingMeshPointIndex() {
        return require(modelingMeshPointIndex, "cubism.editor-model.modeling-mesh-point.index");
    }

    VerifiedMethodCallSite morphTargets() {
        return require(morphTargets, "cubism.editor-model.morph-target-set.morph-targets");
    }

    VerifiedMethodCallSite morphTargetKeyValue() {
        return require(morphTargetKeyValue, "cubism.editor-model.morph-target.key-value");
    }

    VerifiedMethodCallSite morphTargetKeyformGuid() {
        return require(morphTargetKeyformGuid, "cubism.editor-model.morph-target.keyform-guid");
    }

    VerifiedMethodCallSite morphTargetOwner() {
        return require(morphTargetOwner, "cubism.editor-model.morph-target.owner");
    }

    VerifiedMethodCallSite morphTargetParameterSource() {
        return require(morphTargetParameterSource, "cubism.editor-model.morph-target.parameter-source");
    }

    VerifiedMethodCallSite parameterBookmarkCarrierTrackSetAllKeyObjects() {
        return require(
                parameterBookmarkCarrierTrackSetAllKeyObjects,
                "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects");
    }

    VerifiedMethodCallSite parameterBookmarkCarrierTrackSetSortedTrack() {
        return require(
                parameterBookmarkCarrierTrackSetSortedTrack,
                "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track");
    }

    VerifiedMethodCallSite parameterBookmarkLabelSetLabels() {
        return require(parameterBookmarkLabelSetLabels, "cubism.editor-model.parameter-bookmark-label-set.labels");
    }

    VerifiedMethodCallSite parameterBookmarkLabelSetOwner() {
        return require(parameterBookmarkLabelSetOwner, "cubism.editor-model.parameter-bookmark-label-set.owner");
    }

    VerifiedMethodCallSite parameterBookmarkLabelCanvasPosition() {
        return require(
                parameterBookmarkLabelCanvasPosition, "cubism.editor-model.parameter-bookmark-label.canvas-position");
    }

    VerifiedMethodCallSite parameterBookmarkLabelOwnerTrackGuid() {
        return require(
                parameterBookmarkLabelOwnerTrackGuid, "cubism.editor-model.parameter-bookmark-label.owner-track-guid");
    }

    VerifiedMethodCallSite parameterBookmarkLabelParamIds() {
        return require(parameterBookmarkLabelParamIds, "cubism.editor-model.parameter-bookmark-label.param-ids");
    }

    VerifiedMethodCallSite parameterBookmarkLabelTitle() {
        return require(parameterBookmarkLabelTitle, "cubism.editor-model.parameter-bookmark-label.title");
    }

    VerifiedMethodCallSite parameterBookmarkLabelTrackPosition() {
        return require(
                parameterBookmarkLabelTrackPosition, "cubism.editor-model.parameter-bookmark-label.track-position");
    }

    VerifiedMethodCallSite parameterBookmarkLabelViewPosition() {
        return require(
                parameterBookmarkLabelViewPosition, "cubism.editor-model.parameter-bookmark-label.view-position");
    }

    VerifiedMethodCallSite parameterBookmarkLabelWindowPosition() {
        return require(
                parameterBookmarkLabelWindowPosition, "cubism.editor-model.parameter-bookmark-label.window-position");
    }

    VerifiedMethodCallSite controllableSourceId() {
        return require(controllableSourceId, "cubism.editor-model.parameter-controllable-source.id");
    }

    VerifiedMethodCallSite controllableSourceLocalName() {
        return require(controllableSourceLocalName, "cubism.editor-model.parameter-controllable-source.local-name");
    }

    VerifiedMethodCallSite parameterControllableSourceLocked() {
        return require(parameterControllableSourceLocked, "cubism.editor-model.parameter-controllable-source.locked");
    }

    VerifiedMethodCallSite parameterControllableSourceVisible() {
        return require(parameterControllableSourceVisible, "cubism.editor-model.parameter-controllable-source.visible");
    }

    VerifiedMethodCallSite keyformGrid() {
        return require(keyformGrid, "cubism.editor-model.parameter-controllable.keyform-grid");
    }

    VerifiedMethodCallSite morphTargetSet() {
        return require(morphTargetSet, "cubism.editor-model.parameter-controllable.morph-target-set");
    }

    VerifiedMethodCallSite parameterGroupId() {
        return require(parameterGroupId, "cubism.editor-model.parameter-group.id");
    }

    VerifiedMethodCallSite parameterGroupLabelColor() {
        return require(parameterGroupLabelColor, "cubism.editor-model.parameter-group.label-color");
    }

    VerifiedMethodCallSite parameterGroupName() {
        return require(parameterGroupName, "cubism.editor-model.parameter-group.name");
    }

    VerifiedMethodCallSite parameterSourceId() {
        return require(parameterSourceId, "cubism.editor-model.parameter-source.id");
    }

    VerifiedMethodCallSite parameterSourceName() {
        return require(parameterSourceName, "cubism.editor-model.parameter-source.name");
    }

    VerifiedMethodCallSite parameterSourceParamType() {
        return require(parameterSourceParamType, "cubism.editor-model.parameter-source.param-type");
    }

    VerifiedMethodCallSite partFormOpacity() {
        return require(partFormOpacity, "cubism.editor-model.part-form.opacity");
    }

    VerifiedMethodCallSite partIdValue() {
        return require(partIdValue, "cubism.editor-model.part-id.value");
    }

    VerifiedMethodCallSite partSourceId() {
        return require(partSourceId, "cubism.editor-model.part-source.id");
    }

    VerifiedMethodCallSite pointSelectorSelectedPoints() {
        return require(pointSelectorSelectedPoints, "cubism.editor-model.point-selector.selected-points");
    }

    VerifiedMethodCallSite pointX() {
        return require(pointX, "cubism.editor-model.point.x");
    }

    VerifiedMethodCallSite pointY() {
        return require(pointY, "cubism.editor-model.point.y");
    }

    VerifiedMethodCallSite rotationFormAngle() {
        return require(rotationFormAngle, "cubism.editor-model.rotation-form.angle");
    }

    VerifiedMethodCallSite rotationFormOriginX() {
        return require(rotationFormOriginX, "cubism.editor-model.rotation-form.origin-x");
    }

    VerifiedMethodCallSite rotationFormOriginY() {
        return require(rotationFormOriginY, "cubism.editor-model.rotation-form.origin-y");
    }

    VerifiedMethodCallSite rotationFormReflectX() {
        return require(rotationFormReflectX, "cubism.editor-model.rotation-form.reflect-x");
    }

    VerifiedMethodCallSite rotationFormReflectY() {
        return require(rotationFormReflectY, "cubism.editor-model.rotation-form.reflect-y");
    }

    VerifiedMethodCallSite rotationFormScale() {
        return require(rotationFormScale, "cubism.editor-model.rotation-form.scale");
    }

    VerifiedMethodCallSite splineCurvePointPoint() {
        return require(splineCurvePointPoint, "cubism.editor-model.spline-curve-point.point");
    }

    VerifiedMethodCallSite liveTrackFormEdit() {
        return require(liveTrackFormEdit, "cubism.editor-model.track-model.form-edit");
    }

    VerifiedMethodCallSite trackSourceGuid() {
        return require(trackSourceGuid, "cubism.editor-model.track-source.guid");
    }

    VerifiedMethodCallSite vectorX() {
        return require(vectorX, "cubism.editor-model.vector.x");
    }

    VerifiedMethodCallSite vectorY() {
        return require(vectorY, "cubism.editor-model.vector.y");
    }

    VerifiedMethodCallSite warpFormPositions() {
        return require(warpFormPositions, "cubism.editor-model.warp-form.positions");
    }

    private VerifiedMemberResolver requireActiveResolver(final String alias) {
        if (bundle.isClosed()) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "HistoryDecoderCallSites has been closed.",
                    null);
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        if (resolver == null) {
            throw missing(alias);
        }
        return resolver;
    }

    private static <T> T require(final T handle, final String alias) {
        if (handle == null) {
            throw missing(alias);
        }
        return handle;
    }

    static VerifiedAccessException missing(final String alias) {
        return new VerifiedAccessException(
                alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
    }
}
