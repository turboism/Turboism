package dev.turboism.adapter.cubism.shapecopypaste;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.callsite.CallSiteScope;
import dev.turboism.mapping.verification.ShapeCopyPasteVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Production {@link ShapeCopyPasteHostBridge} backed strictly by {@link VerifiedMemberResolver}
 * and {@link ShapeCopyPasteVerificationManifest}.
 *
 * <p>Contains zero hardcoded obfuscated host class/method/field names, zero bare Cubism version
 * strings, and zero polling loops.</p>
 */
public final class VerifiedShapeCopyPasteHostBridge implements ShapeCopyPasteHostBridge {
    private static final CallSiteScope<GeneratedShapeCopyPasteCallSites> CALL_SITE_SCOPE = new CallSiteScope<>(
            GeneratedShapeCopyPasteCallSites::bind,
            GeneratedShapeCopyPasteCallSites::isClosed,
            GeneratedShapeCopyPasteCallSites::close);

    static final String ALIAS_UTIL_INSTANCE = "shape.copypaste.util.instance";
    static final String ALIAS_UTIL_COPY_ONE = "shape.copypaste.util.copy-one";
    static final String ALIAS_CONTROLLABLE_GET_CALCULATED_FORM = "shape.copypaste.controllable.get-calculated-form";
    static final String ALIAS_CONTROLLABLE_GET_GUID = "shape.copypaste.controllable.get-guid";
    static final String ALIAS_CONTROLLABLE_GET_CURRENT_KEYFORM = "shape.copypaste.controllable.get-current-keyform";
    static final String ALIAS_CONTROLLABLE_GET_INTERPOLATED_FORM = "shape.copypaste.controllable.get-interpolated-form";
    static final String ALIAS_CONTROLLABLE_GET_SOURCE = "shape.copypaste.controllable.get-source";
    static final String ALIAS_CONTROLLABLE_SOURCE_GET_HANDLER = "shape.copypaste.controllable-source.get-handler";
    static final String ALIAS_CONTROLLABLE_HANDLER_CREATE_UNDO_KEYFORM_EDIT =
            "shape.copypaste.controllable-handler.create-undo-keyform-edit";
    static final String ALIAS_COPYABLE_COPY_DEFAULT = "shape.copypaste.copyable.copy-default";
    static final String ALIAS_FORM_GET_ALL_POINT_REF = "shape.copypaste.form.get-all-point-ref";
    static final String ALIAS_COPY_DATA_WEIGHT_LIST = "shape.copypaste.copy-data.weight-list";
    static final String ALIAS_TYPE_ART_MESH = "shape.copypaste.type.art-mesh";
    static final String ALIAS_TYPE_ART_PATH = "shape.copypaste.type.art-path";
    static final String ALIAS_TYPE_WARP_DEFORMER = "shape.copypaste.type.warp-deformer";
    static final String ALIAS_TYPE_ROTATION_DEFORMER = "shape.copypaste.type.rotation-deformer";
    static final String ALIAS_V50_BLEND_PASTE = "shape.copypaste.v50.blend-paste";
    static final String ALIAS_V52_APPLY_MAP = "shape.copypaste.v52.apply-map";
    static final String ALIAS_V52_CACHE_ENTRY_CTOR = "shape.copypaste.v52.cache-entry.ctor";
    static final String ALIAS_V52_PASTE_OPTION_CTOR = "shape.copypaste.v52.paste-option.ctor";
    static final String ALIAS_V52_PASTE_OPTION_HAS_MIRROR = "shape.copypaste.v52.paste-option.has-mirror";
    static final String ALIAS_V52_PASTE_OPTION_DISABLE_NON_MORPH = "shape.copypaste.v52.paste-option.disable-non-morph";
    static final String ALIAS_V52_PASTE_OPTION_ITEM_PLAIN_CTOR = "shape.copypaste.v52.paste-option.item-plain.ctor";
    static final String ALIAS_V52_PASTE_OPTION_ITEM_ANGLE_CTOR = "shape.copypaste.v52.paste-option.item-angle.ctor";
    static final String ALIAS_V52_PASTE_OPTION_ITEM_POSITION_CTOR =
            "shape.copypaste.v52.paste-option.item-position.ctor";
    static final String ALIAS_V53_PASTE_OPTION_ITEM_PLAIN_CTOR = "shape.copypaste.v53.paste-option.item-plain.ctor";
    static final String ALIAS_V53_PASTE_OPTION_ITEM_ANGLE_CTOR = "shape.copypaste.v53.paste-option.item-angle.ctor";
    static final String ALIAS_V53_PASTE_OPTION_ITEM_POSITION_CTOR =
            "shape.copypaste.v53.paste-option.item-position.ctor";
    static final String ALIAS_V52_MIRROR_AXIS_NONE = "shape.copypaste.v52.mirror-axis.none";
    static final String ALIAS_V52_MIRROR_AXIS_VERTICAL = "shape.copypaste.v52.mirror-axis.vertical";
    static final String ALIAS_V52_MIRROR_AXIS_HORIZONTAL = "shape.copypaste.v52.mirror-axis.horizontal";
    static final String ALIAS_V52_COPY_DATA_GET_FORM = "shape.copypaste.v52.copy-data.get-form";
    static final String ALIAS_V52_COPY_DATA_IS_MORPH_TARGET = "shape.copypaste.v52.copy-data.is-morph-target";
    static final String ALIAS_V52_COPY_DATA_GET_MIRRORED_FORM = "shape.copypaste.v52.copy-data.get-mirrored-form";
    static final String ALIAS_V52_COPY_DATA_GET_WEIGHTS_FOR_OPTION =
            "shape.copypaste.v52.copy-data.get-weights-for-option";
    static final String ALIAS_V52_FORM_APPLY_BLENDING = "shape.copypaste.v52.form.apply-blending";
    static final String ALIAS_V52_FORM_INTERPOLATE = "shape.copypaste.v52.form.interpolate";
    static final String ALIAS_V52_CONTROLLABLE_SOURCE_GET_MODEL_SOURCE =
            "shape.copypaste.v52.controllable-source.get-model-source";
    static final String ALIAS_V52_CONTROLLABLE_SOURCE_GET_ALL_PARENT_DEFORMERS =
            "shape.copypaste.v52.controllable-source.get-all-parent-deformers";
    static final String ALIAS_V52_MODEL_SOURCE_UPDATE_INSTANCES = "shape.copypaste.v52.model-source.update-instances";
    static final String ALIAS_V53_TYPE_PART = "shape.copypaste.v53.type.part";
    static final String ALIAS_V53_TYPE_ALIAS = "shape.copypaste.v53.type.alias";
    static final String ALIAS_V53_CONSTRAINT_GET_LIST = "shape.copypaste.v53.constraint-set.get-constraints";
    static final String ALIAS_V53_CONSTRAINT_REMOVE_ALL = "shape.copypaste.v53.constraint-set.remove-all";
    static final String ALIAS_V53_CONSTRAINT_TRY_ADD = "shape.copypaste.v53.constraint-set.try-add";
    static final String ALIAS_V53_CONSTRAINT_CREATE_UNDO = "shape.copypaste.v53.constraint-set.create-undo";
    static final String ALIAS_V53_CONSTRAINT_MORPH_PARAM = "shape.copypaste.v53.constraint.get-morph-param";
    static final String ALIAS_V53_CONSTRAINT_CONSTRAINT_PARAM = "shape.copypaste.v53.constraint.get-constraint-param";
    static final String ALIAS_V53_CONSTRAINT_VALUE = "shape.copypaste.v53.constraint.get-constraint-value";
    static final String ALIAS_V53_CONSTRAINT_WEIGHT = "shape.copypaste.v53.constraint.get-blend-weight";

    /** Host {@code MorphTargetBlendWeightConstraintSet.canAdd} key-value duplicate tolerance. */
    static final float CONSTRAINT_VALUE_TOLERANCE = 0.001f;

    /** Native Cubism paste option property keys matching {@code com.live2d.cubism.doc.model.t}. */
    static final String PROP_OPACITY = "OPACITY";

    static final String PROP_DRAW_ORDER = "DRAW_ORDER";
    static final String PROP_COLOR_MULTIPLY = "COLOR_MULTIPLY";
    static final String PROP_COLOR_SCREEN = "COLOR_SCREEN";
    static final String PROP_POSITIONS = "POSITIONS";
    static final String PROP_ORIGIN = "ORIGIN";
    static final String PROP_ANGLE = "ANGLE";
    static final String PROP_SCALE = "SCALE";
    static final String PROP_POINT_WIDTH = "POINT_WIDTH";
    static final String PROP_POINT_COLOR = "POINT_COLOR";
    static final String PROP_POINT_OPACITY = "POINT_OPACITY";
    static final String PROP_POINT_IS_CORNER = "POINT_IS_CORNER";

    private static final String CAPABILITY_ID = "cubism.shape.copy-paste";
    private static final Set<String> V52_CAPABILITY_ALIASES = Set.of(ALIAS_V52_APPLY_MAP, ALIAS_V52_CACHE_ENTRY_CTOR);
    private static final Set<String> V52_PASTE_OPTION_ALIASES = Set.of(
            ALIAS_V52_PASTE_OPTION_CTOR,
            ALIAS_V52_PASTE_OPTION_HAS_MIRROR,
            ALIAS_V52_PASTE_OPTION_DISABLE_NON_MORPH,
            ALIAS_V52_PASTE_OPTION_ITEM_PLAIN_CTOR,
            ALIAS_V52_PASTE_OPTION_ITEM_ANGLE_CTOR,
            ALIAS_V52_PASTE_OPTION_ITEM_POSITION_CTOR,
            ALIAS_V52_MIRROR_AXIS_NONE,
            ALIAS_V52_MIRROR_AXIS_VERTICAL,
            ALIAS_V52_MIRROR_AXIS_HORIZONTAL,
            ALIAS_V52_COPY_DATA_GET_FORM,
            ALIAS_V52_COPY_DATA_IS_MORPH_TARGET,
            ALIAS_V52_COPY_DATA_GET_MIRRORED_FORM,
            ALIAS_V52_COPY_DATA_GET_WEIGHTS_FOR_OPTION,
            ALIAS_V52_FORM_APPLY_BLENDING,
            ALIAS_V52_FORM_INTERPOLATE,
            ALIAS_V52_CONTROLLABLE_SOURCE_GET_MODEL_SOURCE,
            ALIAS_V52_MODEL_SOURCE_UPDATE_INSTANCES);
    private static final Set<String> V53_PASTE_OPTION_ALIASES = Set.of(
            ALIAS_V52_PASTE_OPTION_CTOR,
            ALIAS_V52_PASTE_OPTION_HAS_MIRROR,
            ALIAS_V52_PASTE_OPTION_DISABLE_NON_MORPH,
            ALIAS_V53_PASTE_OPTION_ITEM_PLAIN_CTOR,
            ALIAS_V53_PASTE_OPTION_ITEM_ANGLE_CTOR,
            ALIAS_V53_PASTE_OPTION_ITEM_POSITION_CTOR,
            ALIAS_V52_MIRROR_AXIS_NONE,
            ALIAS_V52_MIRROR_AXIS_VERTICAL,
            ALIAS_V52_MIRROR_AXIS_HORIZONTAL,
            ALIAS_V52_COPY_DATA_GET_FORM,
            ALIAS_V52_COPY_DATA_IS_MORPH_TARGET,
            ALIAS_V52_COPY_DATA_GET_MIRRORED_FORM,
            ALIAS_V52_COPY_DATA_GET_WEIGHTS_FOR_OPTION,
            ALIAS_V52_FORM_APPLY_BLENDING,
            ALIAS_V52_FORM_INTERPOLATE,
            ALIAS_V52_CONTROLLABLE_SOURCE_GET_MODEL_SOURCE,
            ALIAS_V52_MODEL_SOURCE_UPDATE_INSTANCES);
    private static final Set<String> PARENT_DEFORMER_HIERARCHY_ALIASES =
            Set.of(ALIAS_V52_CONTROLLABLE_SOURCE_GET_ALL_PARENT_DEFORMERS);
    private static final Set<String> V53_CAPABILITY_ALIASES = Set.of(
            ALIAS_V53_TYPE_PART,
            ALIAS_V53_TYPE_ALIAS,
            ALIAS_V53_CONSTRAINT_GET_LIST,
            ALIAS_V53_CONSTRAINT_REMOVE_ALL,
            ALIAS_V53_CONSTRAINT_TRY_ADD,
            ALIAS_V53_CONSTRAINT_CREATE_UNDO,
            ALIAS_V53_CONSTRAINT_MORPH_PARAM,
            ALIAS_V53_CONSTRAINT_CONSTRAINT_PARAM,
            ALIAS_V53_CONSTRAINT_VALUE,
            ALIAS_V53_CONSTRAINT_WEIGHT);

    /** Explicit handle for registering non-null host {@code ACUndoable} entries into an active {@code GroupUndo}. */
    @FunctionalInterface
    public interface UndoRegistrar {
        /**
         * Admits a non-null host {@code ACUndoable} into the active {@code GroupUndo}.
         *
         * @param undoable non-null host {@code ACUndoable} instance
         */
        void register(Object undoable);
    }

    /** Transactional callback executed inside an active host {@code GroupUndo}. */
    @FunctionalInterface
    public interface UndoGroupAction {
        /**
         * Executes host mutations after registering all required undo items via {@code undoRegistrar}.
         *
         * @param undoRegistrar explicit undo registration handle for the active {@code GroupUndo}
         */
        void execute(UndoRegistrar undoRegistrar);
    }

    /** Callback seam for active-document modeling transactions and object lookup. */
    public interface ModelingSessionAccess {
        /**
         * Returns whether the canvas is currently editing.
         *
         * @return {@code true} if the canvas is currently in an edit state
         */
        boolean isCanvasEditing();

        /**
         * Resolves a host {@code ACParameterControllable} by ID.
         *
         * @param objectId stable model object identifier
         * @return host object instance if found
         */
        Optional<Object> findHostObject(String objectId);

        /**
         * Resolves the {@code MorphTargetBlendWeightConstraintSet} for a host object (5.3+).
         *
         * @param hostObject opaque host model object
         * @return host constraint set if available
         */
        Optional<Object> constraintSetOf(Object hostObject);

        /**
         * Executes {@code body} inside a single atomic host Undo transaction with non-empty undo
         * enforcement and rollback on error.
         *
         * @param undoLabel undo group label
         * @param body transactional callback receiving an explicit {@link UndoRegistrar}
         */
        void runInUndoGroup(String undoLabel, UndoGroupAction body);

        /**
         * Reads effective host paste-blend settings.
         *
         * @return current paste-blend settings snapshot
         */
        PasteBlendSettingsSnapshot readPasteBlendSettings();

        /**
         * Writes host paste-blend settings with readback verification and rollback on failure.
         *
         * @param overwriteKeyform whether paste-blend overwrites existing keyform values
         * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
         * @return readback-verified settings snapshot
         */
        PasteBlendSettingsSnapshot writePasteBlendSettings(boolean overwriteKeyform, float blendWeight);
    }

    private final VerifiedMemberResolver resolver;
    private final ModelingSessionAccess session;
    private final GeneratedShapeCopyPasteOptionsCallSites pasteOptionHandles;
    private final boolean v52Authorized;
    private final boolean v53Authorized;
    private final boolean v52PasteOptionsAuthorized;
    private final boolean v53PasteOptionsAuthorized;
    private final boolean parentDeformerHierarchyAuthorized;

    /**
     * Creates a verified host bridge bound to a {@link VerifiedMemberResolver} for the active
     * Cubism Editor JAR.
     *
     * @param resolver verified member resolver for the {@code shape-copy-paste} manifest
     * @param session active modeling session access seam
     */
    public VerifiedShapeCopyPasteHostBridge(
            final VerifiedMemberResolver resolver, final ModelingSessionAccess session) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.session = Objects.requireNonNull(session, "session");
        this.pasteOptionHandles = GeneratedShapeCopyPasteOptionsCallSites.bind(resolver);
        this.v53Authorized = resolver.authorizesFeature(
                ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, CAPABILITY_ID, V53_CAPABILITY_ALIASES);
        this.v52Authorized = resolver.authorizesFeature(
                        ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, CAPABILITY_ID, V52_CAPABILITY_ALIASES)
                || resolver.authorizesFeature(
                        ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_2,
                        CAPABILITY_ID,
                        V52_CAPABILITY_ALIASES);
        this.v53PasteOptionsAuthorized = resolver.authorizesFeature(
                ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, CAPABILITY_ID, V53_PASTE_OPTION_ALIASES);
        this.v52PasteOptionsAuthorized = resolver.authorizesFeature(
                ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_2, CAPABILITY_ID, V52_PASTE_OPTION_ALIASES);
        this.parentDeformerHierarchyAuthorized = resolver.authorizesFeature(
                        ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3,
                        CAPABILITY_ID,
                        PARENT_DEFORMER_HIERARCHY_ALIASES)
                || resolver.authorizesFeature(
                        ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_2,
                        CAPABILITY_ID,
                        PARENT_DEFORMER_HIERARCHY_ALIASES);
    }

    @Override
    public String cubismVersion() {
        return resolver.cubismVersion();
    }

    @Override
    public boolean supportsMappedPaste() {
        return v52Authorized;
    }

    @Override
    public boolean supportsPasteOptions() {
        return v52PasteOptionsAuthorized || v53PasteOptionsAuthorized;
    }

    @Override
    public boolean supportsConstraintPaste() {
        return v53Authorized;
    }

    @Override
    public boolean isCanvasEditing() {
        return session.isCanvasEditing();
    }

    @Override
    public Optional<ResolvedObject> findObject(final String objectId) {
        return session.findHostObject(objectId)
                .flatMap(hostObject -> classify(hostObject)
                        .map(kind ->
                                new ResolvedObject(objectId, kind, hostObject, resolveVertexCount(hostObject), 0)));
    }

    @Override
    public CapturedShape captureShape(final ResolvedObject source) {
        final Object util =
                CALL_SITE_SCOPE.getStaticField(resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteUtilInstance);
        final Object copyData = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteUtilCopyOne, util, source.hostObject());
        if (copyData == null) {
            throw new IllegalStateException("Host copy returned null shape data for " + source.objectId());
        }
        final int pointWeightCount = resolvePointWeightCount(copyData);
        final ResolvedObject enrichedSource = new ResolvedObject(
                source.objectId(), source.kind(), source.hostObject(), source.vertexCount(), pointWeightCount);
        return new CapturedShape(enrichedSource, copyData);
    }

    @Override
    public void applyBlendPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel) {
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException("At least one blend-paste target pair is required");
        }
        session.runInUndoGroup(undoLabel, undoRegistrar -> {
            final Object util = CALL_SITE_SCOPE.getStaticField(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteUtilInstance);
            if (v52Authorized) {
                final Map<Object, Object> blendMap = new LinkedHashMap<>(pairs.size());
                final Map<Object, String> targetIdsByHost = new LinkedHashMap<>(pairs.size());
                for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                    final ResolvedObject target = pair.getValue();
                    blendMap.put(target.hostObject(), pair.getKey().hostCopyData());
                    targetIdsByHost.putIfAbsent(target.hostObject(), target.objectId());
                }
                final List<Object> cacheEntries = new ArrayList<>(blendMap.size());
                final List<Object> undoables = new ArrayList<>(blendMap.size());
                for (final Map.Entry<Object, String> entry : targetIdsByHost.entrySet()) {
                    final Object targetHost = entry.getKey();
                    final String targetId = entry.getValue();
                    cacheEntries.add(buildV52CacheEntry(targetHost, targetId));
                    undoables.add(createKeyformEditUndo(targetHost, targetId, undoLabel));
                }
                for (final Object undoable : undoables) {
                    undoRegistrar.register(undoable);
                }
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedShapeCopyPasteCallSites::shapeCopypasteV52ApplyMap,
                        util,
                        blendMap,
                        blendWeight,
                        cacheEntries,
                        overwriteKeyform);
            } else {
                final List<Object> copyDataList = new ArrayList<>(pairs.size());
                final List<Object> targetList = new ArrayList<>(pairs.size());
                final List<Object> baseForms = new ArrayList<>(pairs.size());
                final Map<Object, String> distinctTargets = new LinkedHashMap<>(pairs.size());
                for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                    final ResolvedObject target = pair.getValue();
                    final Object targetHost = target.hostObject();
                    copyDataList.add(pair.getKey().hostCopyData());
                    targetList.add(targetHost);
                    baseForms.add(cloneInterpolatedForm(targetHost, target.objectId()));
                    distinctTargets.putIfAbsent(targetHost, target.objectId());
                }
                final List<Object> undoables = new ArrayList<>(distinctTargets.size());
                for (final Map.Entry<Object, String> entry : distinctTargets.entrySet()) {
                    undoables.add(createKeyformEditUndo(entry.getKey(), entry.getValue(), undoLabel));
                }
                for (final Object undoable : undoables) {
                    undoRegistrar.register(undoable);
                }
                CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedShapeCopyPasteCallSites::shapeCopypasteV50BlendPaste,
                        util,
                        copyDataList,
                        blendWeight,
                        targetList,
                        baseForms);
            }
        });
    }

    @Override
    public void applyBlendPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig) {
        Objects.requireNonNull(attributeFilter, "attributeFilter");
        Objects.requireNonNull(mirrorConfig, "mirrorConfig");
        if (attributeFilter.isAllEnabled() && !mirrorConfig.isActive()) {
            applyBlendPaste(pairs, blendWeight, overwriteKeyform, undoLabel);
            return;
        }
        applyPasteWithOptions(pairs, blendWeight, overwriteKeyform, undoLabel, attributeFilter, mirrorConfig);
    }

    @Override
    public void applyMappedPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel) {
        if (!v52Authorized) {
            throw new UnsupportedOperationException("Multi-object mapped paste is not verified for this host");
        }
        applyBlendPaste(pairs, blendWeight, overwriteKeyform, undoLabel);
    }

    @Override
    public void applyMappedPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig) {
        if (!v52Authorized) {
            throw new UnsupportedOperationException("Multi-object mapped paste is not verified for this host");
        }
        applyBlendPaste(pairs, blendWeight, overwriteKeyform, undoLabel, attributeFilter, mirrorConfig);
    }

    private void applyPasteWithOptions(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig) {
        if (!supportsPasteOptions()) {
            throw new UnsupportedOperationException(
                    "Selective attribute filtering and mirrored paste are not verified for this host");
        }
        if (pairs.isEmpty()) {
            throw new IllegalArgumentException("At least one paste target pair is required");
        }
        session.runInUndoGroup(undoLabel, undoRegistrar -> {
            final Map<Object, TargetFormSnapshot> snapshotsByHost = new LinkedHashMap<>(pairs.size());
            final List<Object> undoables = new ArrayList<>(pairs.size());
            for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                final ResolvedObject target = pair.getValue();
                final Object targetHost = target.hostObject();
                if (!snapshotsByHost.containsKey(targetHost)) {
                    snapshotsByHost.put(targetHost, captureTargetFormSnapshot(targetHost, target.objectId()));
                    undoables.add(createKeyformEditUndo(targetHost, target.objectId(), undoLabel));
                }
            }
            for (final Object undoable : undoables) {
                undoRegistrar.register(undoable);
            }
            if (overwriteKeyform) {
                for (final TargetFormSnapshot snapshot : snapshotsByHost.values()) {
                    if (snapshot.currentKeyform() != null) {
                        pasteOptionHandles
                                .formInterpolate()
                                .invoke(snapshot.currentKeyform(), snapshot.currentKeyformClone(), 1.0f);
                    }
                }
            }
            final List<Map.Entry<CapturedShape, ResolvedObject>> deformerPairs = new ArrayList<>();
            final List<Map.Entry<CapturedShape, ResolvedObject>> nonDeformerPairs = new ArrayList<>();
            for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                final ShapeObjectKind kind = pair.getValue().kind();
                if (kind == ShapeObjectKind.WARP_DEFORMER || kind == ShapeObjectKind.ROTATION_DEFORMER) {
                    deformerPairs.add(pair);
                } else {
                    nonDeformerPairs.add(pair);
                }
            }
            final Map<OptionCacheKey, CachedPasteOption> optionCache = new HashMap<>();
            if (!deformerPairs.isEmpty()) {
                if (!mirrorConfig.isActive() || deformerPairs.size() == 1) {
                    applyPasteOptionsBatch(
                            deformerPairs,
                            snapshotsByHost,
                            blendWeight,
                            attributeFilter,
                            mirrorConfig,
                            optionCache,
                            false,
                            true);
                } else if (!parentDeformerHierarchyAuthorized) {
                    applyPasteOptionsBatch(
                            deformerPairs,
                            snapshotsByHost,
                            blendWeight,
                            attributeFilter,
                            mirrorConfig,
                            optionCache,
                            true,
                            false);
                } else {
                    for (final List<Map.Entry<CapturedShape, ResolvedObject>> layer :
                            groupDeformersByHierarchyDepth(deformerPairs)) {
                        applyPasteOptionsBatch(
                                layer,
                                snapshotsByHost,
                                blendWeight,
                                attributeFilter,
                                mirrorConfig,
                                optionCache,
                                false,
                                true);
                    }
                }
            }
            if (!nonDeformerPairs.isEmpty()) {
                applyPasteOptionsBatch(
                        nonDeformerPairs,
                        snapshotsByHost,
                        blendWeight,
                        attributeFilter,
                        mirrorConfig,
                        optionCache,
                        false,
                        false);
            }
        });
    }

    private List<List<Map.Entry<CapturedShape, ResolvedObject>>> groupDeformersByHierarchyDepth(
            final List<Map.Entry<CapturedShape, ResolvedObject>> deformerPairs) {
        final int count = deformerPairs.size();
        final Object[] sources = new Object[count];
        final Set<Object> batchSources = Collections.newSetFromMap(new IdentityHashMap<>(count));
        for (int i = 0; i < count; i++) {
            final Object source = pasteOptionHandles
                    .controllableGetSource()
                    .invoke(deformerPairs.get(i).getValue().hostObject());
            sources[i] = source;
            if (source != null) {
                batchSources.add(source);
            }
        }
        final List<List<Map.Entry<CapturedShape, ResolvedObject>>> layers = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            int depth = 0;
            final Object source = sources[i];
            if (source != null) {
                final Object ancestorsObj = pasteOptionHandles
                        .controllableSourceGetAllParentDeformers()
                        .invoke(source);
                if (ancestorsObj instanceof Iterable<?> ancestors) {
                    final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
                    visited.add(source);
                    for (final Object ancestor : ancestors) {
                        if (ancestor == null || !visited.add(ancestor)) {
                            break;
                        }
                        if (batchSources.contains(ancestor)) {
                            depth++;
                        }
                    }
                }
            }
            while (layers.size() <= depth) {
                layers.add(new ArrayList<>());
            }
            layers.get(depth).add(deformerPairs.get(i));
        }
        return layers;
    }

    private void applyPasteOptionsBatch(
            final List<Map.Entry<CapturedShape, ResolvedObject>> batch,
            final Map<Object, TargetFormSnapshot> snapshotsByHost,
            final float blendWeight,
            final ShapePasteAttributeFilter attributeFilter,
            final ShapeMirrorPasteConfig mirrorConfig,
            final Map<OptionCacheKey, CachedPasteOption> optionCache,
            final boolean updateModelInstancesAfterEach,
            final boolean updateModelInstancesAfterBatch) {
        final Set<Object> pendingModelSources =
                updateModelInstancesAfterBatch ? Collections.newSetFromMap(new IdentityHashMap<>()) : null;
        for (final Map.Entry<CapturedShape, ResolvedObject> pair : batch) {
            final Object copyData = pair.getKey().hostCopyData();
            final ResolvedObject target = pair.getValue();
            final Object targetHost = target.hostObject();
            final TargetFormSnapshot snapshot = snapshotsByHost.get(targetHost);
            final boolean isMorphTarget = Boolean.TRUE.equals(
                    pasteOptionHandles.copyDataIsMorphTarget().invoke(copyData));
            final CachedPasteOption cachedOption =
                    optionCache.computeIfAbsent(new OptionCacheKey(target.kind(), isMorphTarget), key -> {
                        final Object descriptor = buildPasteOptionDescriptor(key.kind(), attributeFilter, mirrorConfig);
                        if (key.morphTarget()) {
                            pasteOptionHandles.pasteOptionDisableNonMorph().invoke(descriptor);
                        }
                        final boolean hasMirror = Boolean.TRUE.equals(
                                pasteOptionHandles.pasteOptionHasMirror().invoke(descriptor));
                        return new CachedPasteOption(descriptor, hasMirror);
                    });
            final Object optionDescriptor = cachedOption.optionDescriptor();
            final boolean hasMirror = cachedOption.hasMirror();
            final Object sourceForm = hasMirror
                    ? pasteOptionHandles.copyDataGetMirroredForm().invoke(copyData, optionDescriptor, targetHost)
                    : pasteOptionHandles.copyDataGetForm().invoke(copyData);
            if (sourceForm == null) {
                throw new IllegalStateException("Host returned null source form for " + target.objectId());
            }
            final Object weights =
                    pasteOptionHandles.copyDataGetWeightsForOption().invoke(copyData, optionDescriptor);
            if (snapshot.currentKeyform() != null) {
                pasteOptionHandles
                        .formApplyBlending()
                        .invoke(
                                snapshot.currentKeyform(),
                                sourceForm,
                                blendWeight,
                                weights,
                                optionDescriptor,
                                snapshot.interpolatedFormClone());
            }
            if (updateModelInstancesAfterEach || updateModelInstancesAfterBatch) {
                final Object source = pasteOptionHandles.controllableGetSource().invoke(targetHost);
                if (source != null) {
                    final Object modelSource = pasteOptionHandles
                            .controllableSourceGetModelSource()
                            .invoke(source);
                    if (modelSource != null) {
                        if (updateModelInstancesAfterEach) {
                            pasteOptionHandles.modelSourceUpdateInstances().invoke(modelSource);
                        } else {
                            pendingModelSources.add(modelSource);
                        }
                    }
                }
            }
        }
        if (pendingModelSources != null) {
            for (final Object modelSource : pendingModelSources) {
                pasteOptionHandles.modelSourceUpdateInstances().invoke(modelSource);
            }
        }
    }

    private record OptionCacheKey(ShapeObjectKind kind, boolean morphTarget) {}

    private record CachedPasteOption(Object optionDescriptor, boolean hasMirror) {}

    private Object buildPasteOptionDescriptor(
            final ShapeObjectKind kind, final ShapePasteAttributeFilter filter, final ShapeMirrorPasteConfig mirror) {
        final Object hostAxis = resolveMirrorAxis(mirror);
        final float axisPosition = mirror.isActive() ? mirror.axisPosition() : 0.0f;
        final boolean reflectAngle = mirror.isActive() && mirror.reflectAngle();
        final boolean adjustPointOrder = mirror.isActive() && mirror.adjustPointOrder();
        final List<Object> items = new ArrayList<>();
        switch (kind) {
            case ART_MESH -> {
                items.add(constructPlainItem(PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(PROP_DRAW_ORDER, filter.drawOrder(), false));
                items.add(constructPlainItem(PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(
                        constructPositionItem(PROP_POSITIONS, filter.positions(), true, hostAxis, axisPosition, false));
            }
            case ART_PATH -> {
                items.add(constructPlainItem(PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(PROP_DRAW_ORDER, filter.drawOrder(), false));
                items.add(constructPlainItem(PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructPositionItem(
                        PROP_POSITIONS, filter.positions(), false, hostAxis, axisPosition, false));
                items.add(constructPlainItem(PROP_POINT_WIDTH, filter.artPathWidth(), false));
                items.add(constructPlainItem(PROP_POINT_COLOR, filter.artPathColor(), false));
                items.add(constructPlainItem(PROP_POINT_OPACITY, filter.artPathOpacity(), false));
                items.add(constructPlainItem(PROP_POINT_IS_CORNER, filter.artPathCorner(), false));
            }
            case ROTATION_DEFORMER -> {
                items.add(constructPlainItem(PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructAngleItem(PROP_ANGLE, filter.rotationAngle(), false, reflectAngle));
                items.add(constructPositionItem(PROP_ORIGIN, filter.positions(), false, hostAxis, axisPosition, false));
                items.add(constructPlainItem(PROP_SCALE, filter.rotationScale(), false));
            }
            case WARP_DEFORMER -> {
                items.add(constructPlainItem(PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(PROP_COLOR_SCREEN, filter.screenColor(), false));
                items.add(constructPositionItem(
                        PROP_POSITIONS, filter.positions(), true, hostAxis, axisPosition, adjustPointOrder));
            }
            case PART, ALIAS -> {
                items.add(constructPlainItem(PROP_OPACITY, filter.opacity(), false));
                items.add(constructPlainItem(PROP_DRAW_ORDER, filter.drawOrder(), false));
                items.add(constructPlainItem(PROP_COLOR_MULTIPLY, filter.multiplyColor(), false));
                items.add(constructPlainItem(PROP_COLOR_SCREEN, filter.screenColor(), false));
            }
        }
        return pasteOptionHandles.pasteOptionCtor().construct(items);
    }

    private Object resolveMirrorAxis(final ShapeMirrorPasteConfig mirror) {
        if (!mirror.isActive()) {
            return pasteOptionHandles.mirrorAxisNone().readStatic();
        }
        return switch (mirror.axis()) {
            case NONE -> pasteOptionHandles.mirrorAxisNone().readStatic();
            case VERTICAL -> pasteOptionHandles.mirrorAxisVertical().readStatic();
            case HORIZONTAL -> pasteOptionHandles.mirrorAxisHorizontal().readStatic();
        };
    }

    private Object constructPlainItem(final String name, final boolean enabled, final boolean isPointProperty) {
        if (v53PasteOptionsAuthorized) {
            return pasteOptionHandles.v53PasteOptionItemPlainCtor().construct(name, enabled, isPointProperty);
        }
        return pasteOptionHandles.v52PasteOptionItemPlainCtor().construct(name, enabled);
    }

    private Object constructAngleItem(
            final String name, final boolean enabled, final boolean isPointProperty, final boolean reflectAngle) {
        if (v53PasteOptionsAuthorized) {
            return pasteOptionHandles
                    .v53PasteOptionItemAngleCtor()
                    .construct(name, enabled, isPointProperty, reflectAngle);
        }
        return pasteOptionHandles.v52PasteOptionItemAngleCtor().construct(name, enabled, reflectAngle);
    }

    private Object constructPositionItem(
            final String name,
            final boolean enabled,
            final boolean isPointProperty,
            final Object hostAxis,
            final float axisPosition,
            final boolean adjustOrder) {
        if (v53PasteOptionsAuthorized) {
            return pasteOptionHandles
                    .v53PasteOptionItemPositionCtor()
                    .construct(name, enabled, isPointProperty, hostAxis, axisPosition, adjustOrder);
        }
        return pasteOptionHandles
                .v52PasteOptionItemPositionCtor()
                .construct(name, enabled, hostAxis, axisPosition, adjustOrder);
    }

    private TargetFormSnapshot captureTargetFormSnapshot(final Object hostObject, final String objectId) {
        final Object currentKeyform =
                pasteOptionHandles.controllableGetCurrentKeyform().invoke(hostObject);
        final Object currentKeyformClone;
        if (currentKeyform != null) {
            currentKeyformClone = pasteOptionHandles.copyableCopyDefault().invokeStatic(currentKeyform, null, 1, null);
            if (currentKeyformClone == null) {
                throw new IllegalStateException("Host keyform clone returned null for " + objectId);
            }
        } else {
            currentKeyformClone = null;
        }
        final Object interpolatedFormClone = cloneInterpolatedForm(hostObject, objectId);
        return new TargetFormSnapshot(currentKeyform, currentKeyformClone, interpolatedFormClone);
    }

    private record TargetFormSnapshot(
            Object currentKeyform, Object currentKeyformClone, Object interpolatedFormClone) {}

    @Override
    public void applyConstraintPaste(
            final ResolvedObject source,
            final List<ResolvedObject> targets,
            final boolean overwriteExisting,
            final String undoLabel) {
        if (!v53Authorized) {
            throw new UnsupportedOperationException("Constraint paste is not verified for this host");
        }
        if (targets.isEmpty()) {
            throw new IllegalArgumentException("At least one constraint-paste target is required");
        }
        final Object sourceConstraintSet = session.constraintSetOf(source.hostObject())
                .orElseThrow(() -> new IllegalStateException("Constraint set unavailable for " + source.objectId()));
        final List<ConstraintEntry> sourceEntries = readConstraintEntries(sourceConstraintSet, source.objectId(), true);
        session.runInUndoGroup(undoLabel, undoRegistrar -> {
            for (final ResolvedObject target : targets) {
                final Object targetConstraintSet = session.constraintSetOf(target.hostObject())
                        .orElseThrow(
                                () -> new IllegalStateException("Constraint set unavailable for " + target.objectId()));
                final Object undo = CALL_SITE_SCOPE.call(
                        resolver,
                        GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintSetCreateUndo,
                        targetConstraintSet,
                        undoLabel);
                if (undo == null) {
                    throw new IllegalStateException("Host returned null constraint undoable for " + target.objectId());
                }
                undoRegistrar.register(undo);
                if (overwriteExisting && !sourceEntries.isEmpty()) {
                    removeConflictingConstraints(targetConstraintSet, target.objectId(), sourceEntries);
                }
                for (final ConstraintEntry entry : sourceEntries) {
                    // Per native Cubism semantics, tryAdd returns false when an equivalent key
                    // already exists within 0.001f tolerance; skip duplicate rejections instead
                    // of failing the transaction.
                    CALL_SITE_SCOPE.call(
                            resolver,
                            GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintSetTryAdd,
                            targetConstraintSet,
                            entry.morphParam(),
                            entry.constraintParam(),
                            entry.constraintValue(),
                            entry.blendWeight());
                }
            }
        });
    }

    private List<ConstraintEntry> readConstraintEntries(
            final Object constraintSet, final String objectId, final boolean failOnNullListOrEntry) {
        final List<?> constraints = (List<?>) CALL_SITE_SCOPE.call(
                resolver,
                GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintSetGetConstraints,
                constraintSet);
        if (constraints == null) {
            if (failOnNullListOrEntry) {
                throw new IllegalStateException("Host returned null constraint list for " + objectId);
            }
            return List.of();
        }
        final List<ConstraintEntry> entries = new ArrayList<>(constraints.size());
        for (final Object constraint : constraints) {
            if (constraint == null) {
                if (failOnNullListOrEntry) {
                    throw new IllegalStateException("Host returned null constraint entry for " + objectId);
                }
                continue;
            }
            final Object morphParam = CALL_SITE_SCOPE.call(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintGetMorphParam, constraint);
            final Object constraintParam = CALL_SITE_SCOPE.call(
                    resolver,
                    GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintGetConstraintParam,
                    constraint);
            final float constraintValue = (Float) CALL_SITE_SCOPE.call(
                    resolver,
                    GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintGetConstraintValue,
                    constraint);
            final float blendWeight = (Float) CALL_SITE_SCOPE.call(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintGetBlendWeight, constraint);
            entries.add(new ConstraintEntry(constraint, morphParam, constraintParam, constraintValue, blendWeight));
        }
        return entries;
    }

    private void removeConflictingConstraints(
            final Object targetConstraintSet, final String targetObjectId, final List<ConstraintEntry> sourceEntries) {
        final List<ConstraintEntry> existingEntries = readConstraintEntries(targetConstraintSet, targetObjectId, false);
        if (existingEntries.isEmpty()) {
            return;
        }
        final List<Object> conflicting = new ArrayList<>();
        for (final ConstraintEntry existing : existingEntries) {
            for (final ConstraintEntry candidate : sourceEntries) {
                if (Objects.equals(existing.morphParam(), candidate.morphParam())
                        && Objects.equals(existing.constraintParam(), candidate.constraintParam())
                        && isWithinConstraintKeyTolerance(existing.constraintValue(), candidate.constraintValue())) {
                    conflicting.add(existing.hostConstraint());
                    break;
                }
            }
        }
        if (!conflicting.isEmpty()) {
            CALL_SITE_SCOPE.call(
                    resolver,
                    GeneratedShapeCopyPasteCallSites::shapeCopypasteV53ConstraintSetRemoveAll,
                    targetConstraintSet,
                    conflicting);
        }
    }

    private static boolean isWithinConstraintKeyTolerance(final float existingValue, final float candidateValue) {
        return existingValue - CONSTRAINT_VALUE_TOLERANCE <= candidateValue
                && candidateValue <= existingValue + CONSTRAINT_VALUE_TOLERANCE;
    }

    private record ConstraintEntry(
            Object hostConstraint,
            Object morphParam,
            Object constraintParam,
            float constraintValue,
            float blendWeight) {}

    private Object cloneInterpolatedForm(final Object hostObject, final String objectId) {
        final Object interpolatedForm = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableGetInterpolatedForm, hostObject);
        if (interpolatedForm == null) {
            throw new IllegalStateException("Host returned null interpolated form for " + objectId);
        }
        final Object cloned = CALL_SITE_SCOPE.callStatic(
                resolver,
                GeneratedShapeCopyPasteCallSites::shapeCopypasteCopyableCopyDefault,
                interpolatedForm,
                null,
                1,
                null);
        if (cloned == null) {
            throw new IllegalStateException("Host form clone returned null for " + objectId);
        }
        return cloned;
    }

    private Object buildV52CacheEntry(final Object hostObject, final String objectId) {
        final Object guid = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableGetGuid, hostObject);
        if (guid == null) {
            throw new IllegalStateException("Host returned null GUID for " + objectId);
        }
        final Object currentKeyform = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableGetCurrentKeyform, hostObject);
        final Object currentKeyformClone;
        if (currentKeyform != null) {
            currentKeyformClone = CALL_SITE_SCOPE.callStatic(
                    resolver,
                    GeneratedShapeCopyPasteCallSites::shapeCopypasteCopyableCopyDefault,
                    currentKeyform,
                    null,
                    1,
                    null);
            if (currentKeyformClone == null) {
                throw new IllegalStateException("Host keyform clone returned null for " + objectId);
            }
        } else {
            currentKeyformClone = null;
        }
        final Object interpolatedFormClone = cloneInterpolatedForm(hostObject, objectId);
        return CALL_SITE_SCOPE.instantiate(
                resolver,
                GeneratedShapeCopyPasteCallSites::shapeCopypasteV52CacheEntryCtor,
                guid,
                currentKeyform,
                currentKeyformClone,
                interpolatedFormClone);
    }

    private Object createKeyformEditUndo(final Object hostObject, final String objectId, final String undoLabel) {
        final Object source = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableGetSource, hostObject);
        if (source == null) {
            throw new IllegalStateException("Host returned null parameter-controllable source for " + objectId);
        }
        final Object handler = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableSourceGetHandler, source);
        if (handler == null) {
            throw new IllegalStateException("Host returned null parameter-controllable handler for " + objectId);
        }
        final Object undoable = CALL_SITE_SCOPE.call(
                resolver,
                GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableHandlerCreateUndoKeyformEdit,
                handler,
                undoLabel);
        if (undoable == null) {
            throw new IllegalStateException("Host returned null keyform-edit undoable for " + objectId);
        }
        return undoable;
    }

    @Override
    public PasteBlendSettingsSnapshot readPasteBlendSettings() {
        return session.readPasteBlendSettings();
    }

    @Override
    public PasteBlendSettingsSnapshot writePasteBlendSettings(final boolean overwriteKeyform, final float blendWeight) {
        return session.writePasteBlendSettings(overwriteKeyform, blendWeight);
    }

    private int resolveVertexCount(final Object hostObject) {
        final Object form = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteControllableGetCalculatedForm, hostObject);
        if (form == null) {
            return 0;
        }
        final Object points = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteFormGetAllPointRef, form);
        return points instanceof List<?> list ? list.size() : 0;
    }

    private int resolvePointWeightCount(final Object copyData) {
        final Object weights = CALL_SITE_SCOPE.call(
                resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteCopyDataWeightList, copyData);
        return weights instanceof float[] array ? array.length : 0;
    }

    private Optional<ShapeObjectKind> classify(final Object hostObject) {
        try {
            if (CALL_SITE_SCOPE.matchesType(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteTypeArtMesh, hostObject)) {
                return Optional.of(ShapeObjectKind.ART_MESH);
            }
            if (CALL_SITE_SCOPE.matchesType(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteTypeArtPath, hostObject)) {
                return Optional.of(ShapeObjectKind.ART_PATH);
            }
            if (CALL_SITE_SCOPE.matchesType(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteTypeWarpDeformer, hostObject)) {
                return Optional.of(ShapeObjectKind.WARP_DEFORMER);
            }
            if (CALL_SITE_SCOPE.matchesType(
                    resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteTypeRotationDeformer, hostObject)) {
                return Optional.of(ShapeObjectKind.ROTATION_DEFORMER);
            }
            if (v53Authorized
                    && CALL_SITE_SCOPE.matchesType(
                            resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteV53TypePart, hostObject)) {
                return Optional.of(ShapeObjectKind.PART);
            }
            if (v53Authorized
                    && CALL_SITE_SCOPE.matchesType(
                            resolver, GeneratedShapeCopyPasteCallSites::shapeCopypasteV53TypeAlias, hostObject)) {
                return Optional.of(ShapeObjectKind.ALIAS);
            }
            return Optional.empty();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /**
     * Creates a live delegating service backed by a dynamic provider (fails closed when absent).
     *
     * @param provider dynamic supplier of the active host service
     * @param hostPresent supplier indicating whether the Cubism host is currently present
     * @return delegating {@link dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService}
     */
    public static dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService createDelegating(
            final Supplier<Optional<dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService>> provider,
            final BooleanSupplier hostPresent) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(hostPresent, "hostPresent");
        final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService unavailable =
                dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
        return new dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService() {
            private dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService resolve() {
                if (!hostPresent.getAsBoolean()) {
                    return unavailable;
                }
                return provider.get().orElse(unavailable);
            }

            @Override
            public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
                return resolve().copyShapes(objectIds);
            }

            @Override
            public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
                return resolve().blendPaste(request);
            }

            @Override
            public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
                return resolve().mappedPaste(request);
            }

            @Override
            public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
                return resolve().constraintPaste(request);
            }

            @Override
            public PasteBlendSettingsSnapshot pasteBlendSettings() {
                return resolve().pasteBlendSettings();
            }

            @Override
            public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                    final boolean overwriteKeyform, final float blendWeight) {
                return resolve().updatePasteBlendSettings(overwriteKeyform, blendWeight);
            }

            @Override
            public boolean releaseSession(final String sessionId) {
                return resolve().releaseSession(sessionId);
            }
        };
    }
}
