package dev.turboism.adapter.cubism.command.keyform;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorEditReverseAllKeysRequest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Cohesive execution helper for {@code EDIT_REVERSE_ALL_KEYS}.
 *
 * <p>Mirrors native Live2D Cubism Editor {@code command_editReverseAllKeys} across reviewed releases
 * {@code 5.0.00}–{@code 5.3.05}: traverses {@code CModelSource.getAllObjects()} model-wide,
 * reverses both ordinary {@code KeyformGridSource} bindings and BlendShape
 * {@code KeyFormMorphTargetSet} targets via {@code MorphTargetParameterUtils}
 * ({@code ChangeMorphTargetParameterUndoRedo}), and syncs {@code CExtendedInterpolationExtension}
 * undo and post-edit state in a single atomic {@code GroupUndo}.
 */
public final class ReverseAllKeysSupport {

    /** Selector alias for {@code CModelSource.getAllObjects()}. */
    public static final String MODELING_MODEL_SOURCE_ALL_OBJECTS =
            "cubism.editor-command.modeling.model-source.all-objects";

    /** Selector alias for {@code CEViewContext_FormAnimationView}. */
    public static final String MODELING_FORM_ANIMATION_VIEW_CLASS =
            "cubism.editor-command.modeling.view-context.form-animation.class";

    /** Selector alias for {@code ACParameterControllableSource.getMorphTargetSet()}. */
    public static final String MODELING_CONTROLLABLE_MORPH_TARGET_SET =
            "cubism.editor-command.modeling.controllable.morph-target-set";

    /** Selector alias for {@code KeyFormMorphTargetSet.contains(CParameterGuid)}. */
    public static final String MODELING_MORPH_TARGET_SET_CONTAINS_PARAMETER =
            "cubism.editor-command.modeling.morph-target-set.contains-parameter";

    /** Selector alias for {@code KeyFormMorphTargetSet.getList(CParameterGuid)}. */
    public static final String MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER =
            "cubism.editor-command.modeling.morph-target-set.list-for-parameter";

    /** Selector alias for {@code KeyFormMorphTarget.getKeyValue()}. */
    public static final String MODELING_MORPH_TARGET_KEY_VALUE =
            "cubism.editor-command.modeling.morph-target.key-value";

    /** Selector alias for the {@code MorphTargetParameterUtils} singleton instance. */
    public static final String MODELING_MORPH_TARGET_UTILS_INSTANCE =
            "cubism.editor-command.modeling.morph-target-utils.instance";

    /** Selector alias for {@code MorphTargetParameterUtils.changeParameter(...)}. */
    public static final String MODELING_MORPH_TARGET_UTILS_CHANGE_PARAMETER =
            "cubism.editor-command.modeling.morph-target-utils.change-parameter";

    /** Selector alias for registering {@code CExtendedInterpolationExtension} undo items. */
    public static final String MODELING_EXTENDED_INTERP_ADD_UNDO =
            "cubism.editor-command.modeling.extended-interp.add-undo";

    /** Selector alias for syncing {@code CExtendedInterpolationExtension} state for affected objects. */
    public static final String MODELING_EXTENDED_INTERP_SYNC_OBJECTS =
            "cubism.editor-command.modeling.extended-interp.sync-objects";

    private static final String MODELING_MODEL_SOURCE_ALL_PARAMETERS =
            "cubism.editor-command.modeling.model-source.all-parameters";
    private static final String MODELING_MODEL_SOURCE_UPDATE_INSTANCES =
            "cubism.editor-command.modeling.model-source.update-instances";
    private static final String MODELING_PARAMETER_GUID = "cubism.editor-command.modeling.parameter.guid";
    private static final String MODELING_PARAMETER_ID = "cubism.editor-command.modeling.parameter.id";
    private static final String MODELING_ID_STRING = "cubism.editor-command.modeling.id.string";
    private static final String MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS =
            "cubism.editor-command.modeling.parameter-controllable-source.class";
    private static final String MODELING_CONTROLLABLE_KEYFORM_GRID =
            "cubism.editor-command.modeling.controllable.keyform-grid";
    private static final String MODELING_KEYFORM_GRID_CONTAINS_PARAMETER =
            "cubism.editor-command.modeling.keyform-grid.contains-parameter";
    private static final String MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER =
            "cubism.editor-command.modeling.keyform-grid.reverse-on-parameter";
    private static final String MODELING_EXTENDED_INTERP_INSTANCE =
            "cubism.editor-command.modeling.extended-interp.instance";

    private static final String[] REQUIRED_ALIASES = new String[] {
        MODELING_FORM_ANIMATION_VIEW_CLASS,
        MODELING_MODEL_SOURCE_ALL_PARAMETERS,
        MODELING_MODEL_SOURCE_ALL_OBJECTS,
        MODELING_MODEL_SOURCE_UPDATE_INSTANCES,
        MODELING_PARAMETER_GUID,
        MODELING_PARAMETER_ID,
        MODELING_ID_STRING,
        MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
        MODELING_CONTROLLABLE_KEYFORM_GRID,
        MODELING_KEYFORM_GRID_CONTAINS_PARAMETER,
        MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER,
        MODELING_CONTROLLABLE_MORPH_TARGET_SET,
        MODELING_MORPH_TARGET_SET_CONTAINS_PARAMETER,
        MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER,
        MODELING_MORPH_TARGET_KEY_VALUE,
        MODELING_MORPH_TARGET_UTILS_INSTANCE,
        MODELING_MORPH_TARGET_UTILS_CHANGE_PARAMETER,
        MODELING_EXTENDED_INTERP_INSTANCE,
        MODELING_EXTENDED_INTERP_ADD_UNDO,
        MODELING_EXTENDED_INTERP_SYNC_OBJECTS
    };

    private ReverseAllKeysSupport() {}

    /**
     * Returns a defensive copy of all modeling aliases required by {@code EDIT_REVERSE_ALL_KEYS}.
     *
     * @return defensive copy of required modeling selector aliases
     */
    public static String[] requiredAliases() {
        return REQUIRED_ALIASES.clone();
    }

    /**
     * Checks whether every required modeling alias is present in {@code modelingCommandResolver}.
     *
     * @param modelingCommandResolver verified member resolver for modeling editor commands
     * @return {@code true} iff every required modeling alias is present in {@code modelingCommandResolver}
     */
    public static boolean hasAllRequiredAliases(final VerifiedMemberResolver modelingCommandResolver) {
        for (String alias : REQUIRED_ALIASES) {
            if (!modelingCommandResolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Executes the model-wide key reversal body inside an active modeling edit transaction.
     *
     * @param modelingCommandResolver verified member resolver for modeling editor commands
     * @param modelSource active host {@code CModelSource}
     * @param groupUndo active host {@code GroupUndo} for the modeling transaction
     * @param admitGridSimpleUndo callback that registers a {@code SimpleUndo} for an affected {@code KeyformGridSource}
     * @param admitGroupUndoItem callback that adds an {@code ACUndoable} item to the active {@code GroupUndo}
     * @param request validated reverse-all-keys request containing target parameter IDs
     * @return {@code true} when at least one normal grid or BlendShape morph target was reversed;
     *     {@code false} when any requested parameter is missing or zero targets are affected
     *     (triggering rollback to {@code INVALID_STATE}).
     */
    public static boolean reverseInTransaction(
            final VerifiedMemberResolver modelingCommandResolver,
            final Object modelSource,
            final Object groupUndo,
            final Consumer<Object> admitGridSimpleUndo,
            final Consumer<Object> admitGroupUndoItem,
            final EditorEditReverseAllKeysRequest request) {
        try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(modelingCommandResolver)) {
            final List<Object> paramGuids = resolveParameterGuids(bundle, modelSource, request.parameterIds());
            if (paramGuids == null) {
                return false;
            }
            final Object rawObjects =
                    bundle.bind(MODELING_MODEL_SOURCE_ALL_OBJECTS).invoke(modelSource);
            if (!(rawObjects instanceof List<?> allObjects) || allObjects.isEmpty()) {
                return false;
            }
            final VerifiedClassCheck controllableClass = bundle.bindClass(MODELING_PARAMETER_CONTROLLABLE_SOURCE_CLASS);
            final List<Object> controllables = new ArrayList<>(allObjects.size());
            for (Object obj : allObjects) {
                if (obj != null && controllableClass.isInstance(obj)) {
                    controllables.add(obj);
                }
            }
            if (controllables.isEmpty()) {
                return false;
            }

            final VerifiedMethodCallSite getGrid = bundle.bind(MODELING_CONTROLLABLE_KEYFORM_GRID);
            final VerifiedMethodCallSite gridContains = bundle.bind(MODELING_KEYFORM_GRID_CONTAINS_PARAMETER);
            final VerifiedMethodCallSite gridReverse = bundle.bind(MODELING_KEYFORM_GRID_REVERSE_ON_PARAMETER);
            final VerifiedMethodCallSite getMorphSet = bundle.bind(MODELING_CONTROLLABLE_MORPH_TARGET_SET);
            final VerifiedMethodCallSite morphSetContains = bundle.bind(MODELING_MORPH_TARGET_SET_CONTAINS_PARAMETER);
            final VerifiedMethodCallSite morphSetList = bundle.bind(MODELING_MORPH_TARGET_SET_LIST_FOR_PARAMETER);
            final VerifiedMethodCallSite morphKeyValue = bundle.bind(MODELING_MORPH_TARGET_KEY_VALUE);
            final Object morphTargetUtils =
                    bundle.bindStaticField(MODELING_MORPH_TARGET_UTILS_INSTANCE).readStatic();
            final VerifiedMethodCallSite morphChangeParam = bundle.bind(MODELING_MORPH_TARGET_UTILS_CHANGE_PARAMETER);
            final Object extendedInterp =
                    bundle.bindStaticField(MODELING_EXTENDED_INTERP_INSTANCE).readStatic();
            final VerifiedMethodCallSite extendedInterpAddUndo = bundle.bind(MODELING_EXTENDED_INTERP_ADD_UNDO);
            final VerifiedMethodCallSite extendedInterpSyncObjects = bundle.bind(MODELING_EXTENDED_INTERP_SYNC_OBJECTS);
            if (morphTargetUtils == null || extendedInterp == null) {
                throw new IllegalStateException(
                        "MorphTargetParameterUtils or ExtendedInterpolation singleton resolved to null");
            }

            final List<Object> affectedObjects = new ArrayList<>();
            final Set<Object> affectedObjectSet = Collections.newSetFromMap(new IdentityHashMap<>());
            int affectedCount = 0;
            for (Object paramGuid : paramGuids) {
                for (Object obj : controllables) {
                    boolean objAffected = false;
                    final Object grid = getGrid.invoke(obj);
                    if (grid != null && Boolean.TRUE.equals(gridContains.invoke(grid, paramGuid))) {
                        objAffected = true;
                        affectedCount++;
                    }
                    final Object morphSet = getMorphSet.invoke(obj);
                    if (morphSet != null && Boolean.TRUE.equals(morphSetContains.invoke(morphSet, paramGuid))) {
                        final Object rawMorphTargets = morphSetList.invoke(morphSet, paramGuid);
                        if (rawMorphTargets instanceof List<?> morphTargets) {
                            for (Object morphTarget : morphTargets) {
                                if (morphTarget != null && morphKeyValue.invoke(morphTarget) instanceof Float) {
                                    objAffected = true;
                                    affectedCount++;
                                }
                            }
                        }
                    }
                    if (objAffected && affectedObjectSet.add(obj)) {
                        affectedObjects.add(obj);
                    }
                }
            }
            if (affectedCount == 0 || affectedObjects.isEmpty()) {
                return false;
            }

            extendedInterpAddUndo.invoke(extendedInterp, affectedObjects, groupUndo);

            final Set<Object> undoAdmittedGrids = Collections.newSetFromMap(new IdentityHashMap<>());
            for (Object paramGuid : paramGuids) {
                for (Object obj : affectedObjects) {
                    final Object grid = getGrid.invoke(obj);
                    if (grid != null && Boolean.TRUE.equals(gridContains.invoke(grid, paramGuid))) {
                        if (undoAdmittedGrids.add(grid)) {
                            admitGridSimpleUndo.accept(grid);
                        }
                        gridReverse.invoke(grid, paramGuid);
                    }
                    final Object morphSet = getMorphSet.invoke(obj);
                    if (morphSet != null && Boolean.TRUE.equals(morphSetContains.invoke(morphSet, paramGuid))) {
                        final Object rawMorphTargets = morphSetList.invoke(morphSet, paramGuid);
                        if (rawMorphTargets instanceof List<?> morphTargets) {
                            for (Object morphTarget : morphTargets) {
                                if (morphTarget == null) {
                                    continue;
                                }
                                final Object rawValue = morphKeyValue.invoke(morphTarget);
                                if (!(rawValue instanceof Float keyValue)) {
                                    continue;
                                }
                                final Object morphUndo = morphChangeParam.invoke(
                                        morphTargetUtils,
                                        morphTarget,
                                        paramGuid,
                                        Float.valueOf(-keyValue.floatValue()));
                                if (morphUndo == null) {
                                    throw new IllegalStateException(
                                            "MorphTargetParameterUtils returned null ChangeMorphTargetParameterUndoRedo");
                                }
                                admitGroupUndoItem.accept(morphUndo);
                            }
                        }
                    }
                }
            }

            extendedInterpSyncObjects.invoke(extendedInterp, affectedObjects, Boolean.TRUE);
            bundle.bind(MODELING_MODEL_SOURCE_UPDATE_INSTANCES).invoke(modelSource);
            return true;
        }
    }

    private static List<Object> resolveParameterGuids(
            final VerifiedCallSiteBundle bundle, final Object modelSource, final List<String> parameterIds) {
        final Object rawParameters =
                bundle.bind(MODELING_MODEL_SOURCE_ALL_PARAMETERS).invoke(modelSource);
        if (!(rawParameters instanceof List<?> parameters)) {
            return null;
        }
        final VerifiedMethodCallSite getParamId = bundle.bind(MODELING_PARAMETER_ID);
        final VerifiedMethodCallSite getIdString = bundle.bind(MODELING_ID_STRING);
        final VerifiedMethodCallSite getParamGuid = bundle.bind(MODELING_PARAMETER_GUID);
        final List<Object> paramGuids = new ArrayList<>(parameterIds.size());
        for (String targetId : parameterIds) {
            Object matchedParam = null;
            for (Object param : parameters) {
                if (param == null) {
                    continue;
                }
                final Object idObj = getParamId.invoke(param);
                if (idObj != null && targetId.equals(getIdString.invoke(idObj))) {
                    matchedParam = param;
                    break;
                }
            }
            if (matchedParam == null) {
                return null;
            }
            final Object paramGuid = getParamGuid.invoke(matchedParam);
            if (paramGuid == null) {
                return null;
            }
            paramGuids.add(paramGuid);
        }
        return paramGuids;
    }
}
