package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Module-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.history.decoder}.
 *
 * <p>Binds verified method, field, and class-check handles on demand per {@link VerifiedMemberResolver}
 * inside a {@link VerifiedCallSiteBundle} without retaining a strong reference back to the resolver,
 * preserving lazy host-class loading for unmatched decoders while eliminating repeated string-alias
 * dispatch and per-element {@link ListUndoDecoder.FormFamily} authorization scans on hot paths.</p>
 */
final class HistoryDecoderCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private record ActiveScope(VerifiedMemberResolver resolver, HistoryDecoderCallSites handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final WeakReference<VerifiedMemberResolver> resolverRef;
    private final VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> methods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> staticMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> fields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> staticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedClassCheck> classes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> exactOwnerBinaryNames = new ConcurrentHashMap<>();

    // Precomputed ListUndoDecoder hot-path authorization (metadata-only; loads no host classes).
    private final ListUndoDecoder.FormFamily[] authorizedFormFamilies;
    private final boolean floatColorAlphaAuthorized;
    private final boolean morphKeyformContextAuthorized;

    // Prebound ListUndoDecoder hot-path handles (bound once at open via bundle; closed on close()).
    final VerifiedMethodCallSite listUndo;
    final VerifiedMethodCallSite listRedo;
    final VerifiedMethodCallSite listTarget;
    final VerifiedMethodCallSite formGuid;
    final VerifiedMethodCallSite formGuidValue;
    final VerifiedMethodCallSite partSourceId;
    final VerifiedMethodCallSite partIdValue;
    final VerifiedMethodCallSite controllableSourceId;
    final VerifiedMethodCallSite idValue;
    final VerifiedMethodCallSite controllableSourceLocalName;
    final VerifiedMethodCallSite keyformGrid;
    final VerifiedMethodCallSite keyformGridBindings;
    final VerifiedMethodCallSite keyformGridFormsForGuid;
    final VerifiedClassCheck keyformOnGridClass;
    final VerifiedMethodCallSite keyformOnGridAccessKey;
    final VerifiedClassCheck keyformAccessKeyClass;
    final VerifiedMethodCallSite keyformAccessKeyCoordinates;
    final VerifiedClassCheck keyOnParameterClass;
    final VerifiedMethodCallSite keyOnParameterBinding;
    final VerifiedClassCheck keyformBindingClass;
    final VerifiedMethodCallSite keyformBindingParameter;
    final VerifiedMethodCallSite parameterSourceId;
    final VerifiedMethodCallSite parameterSourceName;
    final VerifiedMethodCallSite keyOnParameterValue;
    final VerifiedMethodCallSite floatColorRed;
    final VerifiedMethodCallSite floatColorGreen;
    final VerifiedMethodCallSite floatColorBlue;
    final VerifiedMethodCallSite floatColorAlpha;
    final VerifiedMethodCallSite morphTargetSet;
    final VerifiedMethodCallSite morphTargets;
    final VerifiedMethodCallSite morphTargetKeyformGuid;
    final VerifiedMethodCallSite morphTargetKeyValue;
    final VerifiedMethodCallSite morphTargetParameterSource;
    final VerifiedMethodCallSite artMeshFormPositions;
    final VerifiedMethodCallSite drawableFormOpacity;
    final VerifiedMethodCallSite glueFormIntensity;
    final VerifiedMethodCallSite partFormOpacity;
    final VerifiedMethodCallSite aliasFormOpacity;
    final VerifiedMethodCallSite deformerFormOpacity;
    final VerifiedMethodCallSite warpFormPositions;
    final VerifiedMethodCallSite rotationFormAngle;
    final VerifiedMethodCallSite rotationFormOriginX;
    final VerifiedMethodCallSite rotationFormOriginY;
    final VerifiedMethodCallSite rotationFormScale;
    final VerifiedMethodCallSite rotationFormReflectX;
    final VerifiedMethodCallSite rotationFormReflectY;

    // Prebound snapshot-decoder handles (bound once at open via bundle; closed on close()).
    final VerifiedClassCheck liveTrackModelClass;
    final VerifiedMethodCallSite liveTrackFormEdit;
    final VerifiedMethodCallSite formEditApply;
    final VerifiedMethodCallSite formEditLocal;
    final VerifiedMethodCallSite formEditFlatten;
    final VerifiedMethodCallSite parameterSourceParamType;

    // Prebound ParameterBookmarkUndoDecoder handles (bound once at open via bundle; closed on close()).
    final VerifiedClassCheck parameterBookmarkLabelSetClass;
    final VerifiedClassCheck parameterBookmarkCarrierTrackSetClass;
    final VerifiedClassCheck parameterBookmarkLabelClass;
    final VerifiedMethodCallSite parameterBookmarkLabelSetOwner;
    final VerifiedMethodCallSite parameterBookmarkLabelSetLabels;
    final VerifiedMethodCallSite parameterBookmarkCarrierTrackSetSortedTrack;
    final VerifiedMethodCallSite parameterBookmarkCarrierTrackSetAllKeyObjects;
    final VerifiedMethodCallSite parameterBookmarkLabelTitle;
    final VerifiedMethodCallSite parameterBookmarkLabelOwnerTrackGuid;
    final VerifiedMethodCallSite parameterBookmarkLabelParamIds;
    final VerifiedMethodCallSite parameterBookmarkLabelTrackPosition;
    final VerifiedMethodCallSite parameterBookmarkLabelCanvasPosition;
    final VerifiedMethodCallSite parameterBookmarkLabelViewPosition;
    final VerifiedMethodCallSite parameterBookmarkLabelWindowPosition;
    final VerifiedMethodCallSite trackSourceGuid;
    final VerifiedMethodCallSite guidValue;
    final VerifiedMethodCallSite vectorX;
    final VerifiedMethodCallSite vectorY;
    final VerifiedMethodCallSite pointX;
    final VerifiedMethodCallSite pointY;

    private HistoryDecoderCallSites(
            final VerifiedMemberResolver resolver,
            final ListUndoDecoder.FormFamily[] authorizedFormFamilies,
            final boolean floatColorAlphaAuthorized,
            final boolean morphKeyformContextAuthorized) {
        this.resolverRef = new WeakReference<>(resolver);
        this.authorizedFormFamilies = authorizedFormFamilies;
        this.floatColorAlphaAuthorized = floatColorAlphaAuthorized;
        this.morphKeyformContextAuthorized = morphKeyformContextAuthorized;
        try {
            this.listUndo = bindOptional(bundle, resolver, "cubism.editor-history.semantic.list.undo");
            this.listRedo = bindOptional(bundle, resolver, "cubism.editor-history.semantic.list.redo");
            this.listTarget = bindOptional(bundle, resolver, "cubism.editor-history.semantic.list.target");
            this.formGuid = bindOptional(bundle, resolver, "cubism.editor-history.semantic.form.guid");
            this.formGuidValue = bindOptional(bundle, resolver, "cubism.editor-model.form-guid.value");
            this.partSourceId = bindOptional(bundle, resolver, "cubism.editor-model.part-source.id");
            this.partIdValue = bindOptional(bundle, resolver, "cubism.editor-model.part-id.value");
            this.controllableSourceId =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-controllable-source.id");
            this.idValue = bindOptional(bundle, resolver, "cubism.editor-model.id.value");
            this.controllableSourceLocalName =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-controllable-source.local-name");
            this.keyformGrid =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-controllable.keyform-grid");
            this.keyformGridBindings = bindOptional(bundle, resolver, "cubism.editor-model.keyform-grid.bindings");
            this.keyformGridFormsForGuid =
                    bindOptional(bundle, resolver, "cubism.editor-history.semantic.keyform-grid.forms-for-guid");
            this.keyformOnGridClass =
                    bindClassOptional(bundle, resolver, "cubism.editor-history.semantic.keyform-on-grid.class");
            this.keyformOnGridAccessKey =
                    bindOptional(bundle, resolver, "cubism.editor-history.semantic.keyform-on-grid.access-key");
            this.keyformAccessKeyClass =
                    bindClassOptional(bundle, resolver, "cubism.editor-history.semantic.keyform-access-key.class");
            this.keyformAccessKeyCoordinates =
                    bindOptional(bundle, resolver, "cubism.editor-history.semantic.keyform-access-key.coordinates");
            this.keyOnParameterClass =
                    bindClassOptional(bundle, resolver, "cubism.editor-history.semantic.key-on-parameter.class");
            this.keyOnParameterBinding =
                    bindOptional(bundle, resolver, "cubism.editor-history.semantic.key-on-parameter.binding");
            this.keyformBindingClass = bindClassOptional(bundle, resolver, "cubism.editor-model.keyform-binding.class");
            this.keyformBindingParameter =
                    bindOptional(bundle, resolver, "cubism.editor-history.semantic.keyform-binding.parameter");
            this.parameterSourceId = bindOptional(bundle, resolver, "cubism.editor-model.parameter-source.id");
            this.parameterSourceName = bindOptional(bundle, resolver, "cubism.editor-model.parameter-source.name");
            this.keyOnParameterValue =
                    bindOptional(bundle, resolver, "cubism.editor-history.semantic.key-on-parameter.value");
            this.floatColorRed = bindOptional(bundle, resolver, "cubism.editor-model.float-color.red");
            this.floatColorGreen = bindOptional(bundle, resolver, "cubism.editor-model.float-color.green");
            this.floatColorBlue = bindOptional(bundle, resolver, "cubism.editor-model.float-color.blue");
            this.floatColorAlpha = bindOptional(bundle, resolver, "cubism.editor-model.float-color.alpha");
            this.morphTargetSet =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-controllable.morph-target-set");
            this.morphTargets = bindOptional(bundle, resolver, "cubism.editor-model.morph-target-set.morph-targets");
            this.morphTargetKeyformGuid =
                    bindOptional(bundle, resolver, "cubism.editor-model.morph-target.keyform-guid");
            this.morphTargetKeyValue = bindOptional(bundle, resolver, "cubism.editor-model.morph-target.key-value");
            this.morphTargetParameterSource =
                    bindOptional(bundle, resolver, "cubism.editor-model.morph-target.parameter-source");
            this.artMeshFormPositions = bindOptional(bundle, resolver, "cubism.editor-model.art-mesh-form.positions");
            this.drawableFormOpacity = bindOptional(bundle, resolver, "cubism.editor-model.drawable-form.opacity");
            this.glueFormIntensity = bindOptional(bundle, resolver, "cubism.editor-model.glue-form.intensity");
            this.partFormOpacity = bindOptional(bundle, resolver, "cubism.editor-model.part-form.opacity");
            this.aliasFormOpacity = bindOptional(bundle, resolver, "cubism.editor-model.alias-form.opacity");
            this.deformerFormOpacity = bindOptional(bundle, resolver, "cubism.editor-model.deformer-form.opacity");
            this.warpFormPositions = bindOptional(bundle, resolver, "cubism.editor-model.warp-form.positions");
            this.rotationFormAngle = bindOptional(bundle, resolver, "cubism.editor-model.rotation-form.angle");
            this.rotationFormOriginX = bindOptional(bundle, resolver, "cubism.editor-model.rotation-form.origin-x");
            this.rotationFormOriginY = bindOptional(bundle, resolver, "cubism.editor-model.rotation-form.origin-y");
            this.rotationFormScale = bindOptional(bundle, resolver, "cubism.editor-model.rotation-form.scale");
            this.rotationFormReflectX = bindOptional(bundle, resolver, "cubism.editor-model.rotation-form.reflect-x");
            this.rotationFormReflectY = bindOptional(bundle, resolver, "cubism.editor-model.rotation-form.reflect-y");
            this.liveTrackModelClass = bindClassOptional(bundle, resolver, "cubism.editor-model.track-model.class");
            this.liveTrackFormEdit = bindOptional(bundle, resolver, "cubism.editor-model.track-model.form-edit");
            this.formEditApply =
                    bindOptional(bundle, resolver, "cubism.editor-model.effect-form-edit.apply-edit-result");
            this.formEditLocal =
                    bindOptional(bundle, resolver, "cubism.editor-model.effect-form-edit.local-form-animation");
            this.formEditFlatten = bindOptional(bundle, resolver, "cubism.editor-model.effect-form-edit.flatten-view");
            this.parameterSourceParamType =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-source.param-type");
            this.parameterBookmarkLabelSetClass =
                    bindClassOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label-set.class");
            this.parameterBookmarkCarrierTrackSetClass = bindClassOptional(
                    bundle, resolver, "cubism.editor-model.parameter-bookmark-carrier-track-set.class");
            this.parameterBookmarkLabelClass =
                    bindClassOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.class");
            this.parameterBookmarkLabelSetOwner =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label-set.owner");
            this.parameterBookmarkLabelSetLabels =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label-set.labels");
            this.parameterBookmarkCarrierTrackSetSortedTrack = bindOptional(
                    bundle, resolver, "cubism.editor-model.parameter-bookmark-carrier-track-set.sorted-track");
            this.parameterBookmarkCarrierTrackSetAllKeyObjects = bindOptional(
                    bundle, resolver, "cubism.editor-model.parameter-bookmark-carrier-track-set.all-key-objects");
            this.parameterBookmarkLabelTitle =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.title");
            this.parameterBookmarkLabelOwnerTrackGuid =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.owner-track-guid");
            this.parameterBookmarkLabelParamIds =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.param-ids");
            this.parameterBookmarkLabelTrackPosition =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.track-position");
            this.parameterBookmarkLabelCanvasPosition =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.canvas-position");
            this.parameterBookmarkLabelViewPosition =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.view-position");
            this.parameterBookmarkLabelWindowPosition =
                    bindOptional(bundle, resolver, "cubism.editor-model.parameter-bookmark-label.window-position");
            this.trackSourceGuid = bindOptional(bundle, resolver, "cubism.editor-model.track-source.guid");
            this.guidValue = bindOptional(bundle, resolver, "cubism.editor-model.guid.value");
            this.vectorX = bindOptional(bundle, resolver, "cubism.editor-model.vector.x");
            this.vectorY = bindOptional(bundle, resolver, "cubism.editor-model.vector.y");
            this.pointX = bindOptional(bundle, resolver, "cubism.editor-model.point.x");
            this.pointY = bindOptional(bundle, resolver, "cubism.editor-model.point.y");
        } catch (final Throwable failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            bundle.closeOnFailure(failure);
            throw failure;
        }
    }

    private static VerifiedMethodCallSite bindOptional(
            final VerifiedCallSiteBundle bundle, final VerifiedMemberResolver resolver, final String alias) {
        if (!resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return bundle.register(resolver.bind(alias));
        } catch (final VerifiedAccessException unavailable) {
            return null;
        }
    }

    private static VerifiedClassCheck bindClassOptional(
            final VerifiedCallSiteBundle bundle, final VerifiedMemberResolver resolver, final String alias) {
        if (!resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return bundle.register(resolver.bindClass(alias));
        } catch (final VerifiedAccessException unavailable) {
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
        return new HistoryDecoderCallSites(
                resolver,
                authorized.toArray(new ListUndoDecoder.FormFamily[0]),
                floatColorAlphaAuthorized,
                morphKeyformContextAuthorized);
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
        methods.clear();
        staticMethods.clear();
        fields.clear();
        staticFields.clear();
        classes.clear();
        exactOwnerBinaryNames.clear();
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
        return isExactInstance(family.classAlias(), value);
    }

    Object invokeFormFamilySource(final ListUndoDecoder.FormFamily family, final Object form) {
        return requireMethod(family.sourceAlias()).invoke(form);
    }

    boolean isFloatColorAlphaAuthorized() {
        return floatColorAlphaAuthorized;
    }

    boolean isMorphKeyformContextAuthorized() {
        return morphKeyformContextAuthorized;
    }

    Object invoke(final String alias, final Object target) {
        return requireMethod(alias).invoke(target);
    }

    Object invoke(final String alias, final Object target, final Object arg0) {
        return requireMethod(alias).invoke(target, arg0);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return requireMethod(alias).invoke(target, arg0, arg1);
    }

    Object invoke(final String alias, final Object target, final Object... arguments) {
        return requireMethod(alias).invoke(target, arguments);
    }

    Object invokeStatic(final String alias) {
        return requireStaticMethod(alias).invokeStatic();
    }

    Object invokeStatic(final String alias, final Object arg0) {
        return requireStaticMethod(alias).invokeStatic(arg0);
    }

    Object invokeStatic(final String alias, final Object... arguments) {
        return requireStaticMethod(alias).invokeStatic(arguments);
    }

    Object readField(final String alias, final Object target) {
        return requireField(alias).read(target);
    }

    Object readStaticField(final String alias) {
        return requireStaticField(alias).readStatic();
    }

    boolean isInstance(final String alias, final Object value) {
        return requireClassCheck(alias).isInstance(value);
    }

    boolean isExactInstance(final String alias, final Object value) {
        if (value == null) {
            return false;
        }
        final String expectedBinaryName = requireExactOwnerBinaryName(alias);
        if (!expectedBinaryName.equals(value.getClass().getName())) {
            return false;
        }
        return requireClassCheck(alias).isExactInstance(value);
    }

    private String requireExactOwnerBinaryName(final String alias) {
        final String existing = exactOwnerBinaryNames.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return exactOwnerBinaryNames.computeIfAbsent(alias, key -> {
            final dev.turboism.mapping.verification.StaticSelector selector = resolver.verifiedSelector(key);
            if (selector.kind() != dev.turboism.mapping.verification.StaticSelector.Kind.CLASS) {
                throw new VerifiedAccessException(
                        key,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Verified host selector is not a class.",
                        null);
            }
            return selector.ownerInternalName().replace('/', '.');
        });
    }

    boolean hasMethod(final String alias) {
        if (bundle.isClosed()) {
            return false;
        }
        if (methods.containsKey(alias)) {
            return true;
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        return resolver != null && resolver.hasAlias(alias);
    }

    VerifiedMethodCallSite requireMethod(final String alias) {
        final VerifiedMethodCallSite existing = methods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return methods.computeIfAbsent(alias, key -> bundle.register(resolver.bind(key)));
    }

    VerifiedMethodCallSite requireStaticMethod(final String alias) {
        final VerifiedMethodCallSite existing = staticMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bindStatic(key)));
    }

    VerifiedFieldHandle requireField(final String alias) {
        final VerifiedFieldHandle existing = fields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return fields.computeIfAbsent(alias, key -> bundle.register(resolver.bindField(key)));
    }

    VerifiedFieldHandle requireStaticField(final String alias) {
        final VerifiedFieldHandle existing = staticFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindStaticField(key)));
    }

    VerifiedClassCheck requireClassCheck(final String alias) {
        final VerifiedClassCheck existing = classes.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return classes.computeIfAbsent(alias, key -> bundle.register(resolver.bindClass(key)));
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

    static VerifiedAccessException missing(final String alias) {
        return new VerifiedAccessException(
                alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
    }
}
