package dev.turboism.adapter.cubism.optimization.modelupdate;

import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/**
 * Pure conservative skip decision for the model full-update entry.
 *
 * <p>Returns {@code true} only when every observable input to the native update is provably
 * identical to the input of the last completed real update, and the host's own
 * {@code lastUpdatedParameterSet} still equals the live parameter set value-for-value.
 * Any null, any unknown, any difference — or any evaluator-side failure — means
 * {@code false} (run native). Contains no host references so the full truth table is
 * testable offline.</p>
 */
public final class UnchangedFramePredicate {

    /** First conservative reason a frame cannot skip the native full update. */
    public enum Decision {
        /** Skip. */
        SKIP,
        /** No baseline. */
        NO_BASELINE,
        /** Missing required state. */
        MISSING_REQUIRED_STATE,
        /** Model or document changed. */
        MODEL_OR_DOCUMENT_CHANGED,
        /** Temporal mode active. */
        TEMPORAL_MODE_ACTIVE,
        /** Selection mode active. */
        SELECTION_MODE_ACTIVE,
        /** Context param present. */
        CONTEXT_PARAM_PRESENT,
        /** Mutable stacks. */
        MUTABLE_STACKS,
        /** Parameters changed. */
        PARAMETERS_CHANGED,
        /** Parameter version changed. */
        PARAMETER_VERSION_CHANGED,
        /** Document modified. */
        DOCUMENT_MODIFIED,
        /** External mutation. */
        EXTERNAL_MUTATION,
        /** View or edit mode changed. */
        VIEW_OR_EDIT_MODE_CHANGED,
        /** Appearance changed. */
        APPEARANCE_CHANGED,
        /** Draw settings changed. */
        DRAW_SETTINGS_CHANGED,
        /** View settings changed. */
        VIEW_SETTINGS_CHANGED,
        /** Update context changed. */
        UPDATE_CONTEXT_CHANGED,
        /** Selection changed. */
        SELECTION_CHANGED,
        /** Render hash changed. */
        RENDER_HASH_CHANGED,
        /** Conflict changed. */
        CONFLICT_CHANGED,
        /** Updater flags changed. */
        UPDATER_FLAGS_CHANGED,
        /** Argument flags changed. */
        ARGUMENT_FLAGS_CHANGED
    }

    private UnchangedFramePredicate() {}

    /** Minimal indexed view over a host parameter set's parameter list. */
    public interface ParamSet {
        /**
         * Number of parameters, or {@code -1} when the set is absent.
         *
         * @return the size
         */
        int size();
        /**
         * Identity of the parameter at {@code index}.
         *
         * @param index the index
         * @return the id at
         */
        Object idAt(int index);
        /**
         * Current value of the parameter at {@code index}.
         *
         * @param index the index
         * @return the value at
         */
        float valueAt(int index);
    }

    /**
     * One frame of predicate inputs read by the bridge before the entry call.
     * Reference fields use identity comparison; floating fields compare by raw bits.
     * Fields that have no counterpart on the host version are neutral
     * ({@code axRenderHash == null}, {@code axStacksEmpty == true},
     * {@code conflictPolygon == false}).
     *
     * @param model the model
     * @param modelingView the modeling view
     * @param document the document
     * @param documentLastModified the document last modified
     * @param parameterSetUpdateVersion the parameter set update version
     * @param viewMode the view mode
     * @param editMode the edit mode
     * @param appearanceSettingD the appearance setting d
     * @param optimizeArtMesh whether optimize art mesh is enabled
     * @param optimizeDeformer whether optimize deformer is enabled
     * @param optimizeDrawOrder whether optimize draw order is enabled
     * @param optimizeHierarchy whether optimize hierarchy is enabled
     * @param maskWarningHint whether mask warning hint is enabled
     * @param blendModeWarningHint whether blend mode warning hint is enabled
     * @param hideSelectedState whether hide selected state is enabled
     * @param highLightDeformerChild whether high light deformer child is enabled
     * @param randomPoseAnimation whether random pose animation is enabled
     * @param externalAppAnimation whether external app animation is enabled
     * @param recording whether recording is enabled
     * @param developSettingH whether develop setting h is enabled
     * @param developSettingK whether develop setting k is enabled
     * @param formAnimationGate whether form animation gate is enabled
     * @param modelEditing whether model editing is enabled
     * @param updaterFlagA whether updater flag a is enabled
     * @param updaterFlagB whether updater flag b is enabled
     * @param updateContextPresent whether update context present is enabled
     * @param updateContextA whether update context a is enabled
     * @param updateContextB whether update context b is enabled
     * @param updateContextC the update context c
     * @param updateContextD whether update context d is enabled
     * @param updateContextE whether update context e is enabled
     * @param updateContextF whether update context f is enabled
     * @param updateContextView the update context view
     * @param updateContextEditMode the update context edit mode
     * @param updateContextSelection the update context selection
     * @param axRenderHash the ax render hash
     * @param axStacksEmpty whether ax stacks empty is enabled
     * @param conflictPolygon whether conflict polygon is enabled
     * @param contextParam the context param
     * @param argAllowAnimation whether arg allow animation is enabled
     * @param argFormAnimation whether arg form animation is enabled
     * @param externalMutationVersion the external mutation version
     */
    public record Frame(
            Object model,
            Object modelingView,
            Object document,
            long documentLastModified,
            int parameterSetUpdateVersion,
            Object viewMode,
            Object editMode,
            float appearanceSettingD,
            boolean optimizeArtMesh,
            boolean optimizeDeformer,
            boolean optimizeDrawOrder,
            boolean optimizeHierarchy,
            boolean maskWarningHint,
            boolean blendModeWarningHint,
            boolean hideSelectedState,
            boolean highLightDeformerChild,
            boolean randomPoseAnimation,
            boolean externalAppAnimation,
            boolean recording,
            boolean developSettingH,
            boolean developSettingK,
            boolean formAnimationGate,
            boolean modelEditing,
            boolean updaterFlagA,
            boolean updaterFlagB,
            boolean updateContextPresent,
            boolean updateContextA,
            boolean updateContextB,
            float updateContextC,
            boolean updateContextD,
            boolean updateContextE,
            boolean updateContextF,
            Object updateContextView,
            Object updateContextEditMode,
            java.util.List<Object> updateContextSelection,
            Object axRenderHash,
            boolean axStacksEmpty,
            boolean conflictPolygon,
            Object contextParam,
            boolean argAllowAnimation,
            boolean argFormAnimation,
            long externalMutationVersion) {
        /**
         * Creates a new {@code Frame} instance.
         *
         * @param model the model
         * @param modelingView the modeling view
         * @param document the document
         * @param documentLastModified the document last modified
         * @param parameterSetUpdateVersion the parameter set update version
         * @param viewMode the view mode
         * @param editMode the edit mode
         * @param appearanceSettingD the appearance setting d
         * @param optimizeArtMesh whether optimize art mesh is enabled
         * @param optimizeDeformer whether optimize deformer is enabled
         * @param optimizeDrawOrder whether optimize draw order is enabled
         * @param optimizeHierarchy whether optimize hierarchy is enabled
         * @param maskWarningHint whether mask warning hint is enabled
         * @param blendModeWarningHint whether blend mode warning hint is enabled
         * @param hideSelectedState whether hide selected state is enabled
         * @param highLightDeformerChild whether high light deformer child is enabled
         * @param randomPoseAnimation whether random pose animation is enabled
         * @param externalAppAnimation whether external app animation is enabled
         * @param recording whether recording is enabled
         * @param developSettingH whether develop setting h is enabled
         * @param developSettingK whether develop setting k is enabled
         * @param formAnimationGate whether form animation gate is enabled
         * @param modelEditing whether model editing is enabled
         * @param updaterFlagA whether updater flag a is enabled
         * @param updaterFlagB whether updater flag b is enabled
         * @param updateContextPresent whether update context present is enabled
         * @param updateContextA whether update context a is enabled
         * @param updateContextB whether update context b is enabled
         * @param updateContextC the update context c
         * @param updateContextD whether update context d is enabled
         * @param updateContextE whether update context e is enabled
         * @param updateContextF whether update context f is enabled
         * @param updateContextView the update context view
         * @param updateContextEditMode the update context edit mode
         * @param updateContextSelection the update context selection
         * @param axRenderHash the ax render hash
         * @param axStacksEmpty whether ax stacks empty is enabled
         * @param conflictPolygon whether conflict polygon is enabled
         * @param contextParam the context param
         * @param argAllowAnimation whether arg allow animation is enabled
         * @param argFormAnimation whether arg form animation is enabled
         */
        public Frame(
                final Object model,
                final Object modelingView,
                final Object document,
                final long documentLastModified,
                final int parameterSetUpdateVersion,
                final Object viewMode,
                final Object editMode,
                final float appearanceSettingD,
                final boolean optimizeArtMesh,
                final boolean optimizeDeformer,
                final boolean optimizeDrawOrder,
                final boolean optimizeHierarchy,
                final boolean maskWarningHint,
                final boolean blendModeWarningHint,
                final boolean hideSelectedState,
                final boolean highLightDeformerChild,
                final boolean randomPoseAnimation,
                final boolean externalAppAnimation,
                final boolean recording,
                final boolean developSettingH,
                final boolean developSettingK,
                final boolean formAnimationGate,
                final boolean modelEditing,
                final boolean updaterFlagA,
                final boolean updaterFlagB,
                final boolean updateContextPresent,
                final boolean updateContextA,
                final boolean updateContextB,
                final float updateContextC,
                final boolean updateContextD,
                final boolean updateContextE,
                final boolean updateContextF,
                final Object updateContextView,
                final Object updateContextEditMode,
                final java.util.List<Object> updateContextSelection,
                final Object axRenderHash,
                final boolean axStacksEmpty,
                final boolean conflictPolygon,
                final Object contextParam,
                final boolean argAllowAnimation,
                final boolean argFormAnimation) {
            this(
                    model,
                    modelingView,
                    document,
                    documentLastModified,
                    parameterSetUpdateVersion,
                    viewMode,
                    editMode,
                    appearanceSettingD,
                    optimizeArtMesh,
                    optimizeDeformer,
                    optimizeDrawOrder,
                    optimizeHierarchy,
                    maskWarningHint,
                    blendModeWarningHint,
                    hideSelectedState,
                    highLightDeformerChild,
                    randomPoseAnimation,
                    externalAppAnimation,
                    recording,
                    developSettingH,
                    developSettingK,
                    formAnimationGate,
                    modelEditing,
                    updaterFlagA,
                    updaterFlagB,
                    updateContextPresent,
                    updateContextA,
                    updateContextB,
                    updateContextC,
                    updateContextD,
                    updateContextE,
                    updateContextF,
                    updateContextView,
                    updateContextEditMode,
                    updateContextSelection,
                    axRenderHash,
                    axStacksEmpty,
                    conflictPolygon,
                    contextParam,
                    argAllowAnimation,
                    argFormAnimation,
                    0L);
        }
    }

    /**
     * The full skip conjunction. {@code previous} is the stored frame of the last
     * completed real update; {@code null} means none has completed and the answer is
     * always {@code false}.
     *
     * @param current inputs read before this entry call
     * @param previous inputs stored by the last completed real update, or null
     * @param parameters live parameter set view
     * @param lastUpdated the model's own last-updated parameter set view
     * @return true only when a skip is provably semantics-preserving
     */
    public static boolean test(
            final Frame current, final Frame previous, final ParamSet parameters, final ParamSet lastUpdated) {
        return check(current, previous, parameters, lastUpdated) == Decision.SKIP;
    }

    /**
     * Returns the first conservative blocker in evaluation order. This is the same
     * decision source used by {@link #test(Frame, Frame, ParamSet, ParamSet)} so
     * diagnostics cannot drift from production behavior.
     *
     * @param current the current
     * @param previous the previous
     * @param parameters the parameters
     * @param lastUpdated the last updated
     * @return the check
     */
    public static Decision check(
            final Frame current, final Frame previous, final ParamSet parameters, final ParamSet lastUpdated) {
        if (current == null || parameters == null || lastUpdated == null) {
            return Decision.MISSING_REQUIRED_STATE;
        }
        if (previous == null) {
            return Decision.NO_BASELINE;
        }
        // Inputs that must exist for any safe decision at all.
        if (current.model() == null
                || current.modelingView() == null
                || current.document() == null
                || !current.updateContextPresent()
                || current.updateContextSelection() == null) {
            return Decision.MISSING_REQUIRED_STATE;
        }
        // Same model and same document generation only.
        if (current.model() != previous.model()
                || current.document() != previous.document()
                || current.modelingView() != previous.modelingView()) {
            return Decision.MODEL_OR_DOCUMENT_CHANGED;
        }
        // Modes that gate work inside the entry method: all must be off now and off then.
        if (current.modelEditing()
                || previous.modelEditing()
                || current.randomPoseAnimation()
                || previous.randomPoseAnimation()
                || current.externalAppAnimation()
                || previous.externalAppAnimation()
                || current.recording()
                || previous.recording()
                || current.developSettingH()
                || previous.developSettingH()
                || current.developSettingK()
                || previous.developSettingK()
                || current.formAnimationGate()
                || previous.formAnimationGate()) {
            return Decision.TEMPORAL_MODE_ACTIVE;
        }
        // The update reads selection-backed lazy lists only in this mode; never skip there.
        if (current.updateContextA() || previous.updateContextA()) {
            return Decision.SELECTION_MODE_ACTIVE;
        }
        // Movie/track contexts pass a non-null context parameter; never skip there.
        if (current.contextParam() != null || previous.contextParam() != null) {
            return Decision.CONTEXT_PARAM_PRESENT;
        }
        // Caller-pre-populated mutable stacks are an input we cannot compare cheaply.
        if (!current.axStacksEmpty() || !previous.axStacksEmpty()) {
            return Decision.MUTABLE_STACKS;
        }
        // The model's own record: current values must equal the last really-updated set.
        if (!parametersEqual(parameters, lastUpdated)) {
            return Decision.PARAMETERS_CHANGED;
        }
        if (current.parameterSetUpdateVersion() != previous.parameterSetUpdateVersion()) {
            return Decision.PARAMETER_VERSION_CHANGED;
        }
        if (current.documentLastModified() != previous.documentLastModified()) {
            return Decision.DOCUMENT_MODIFIED;
        }
        if (current.externalMutationVersion() != previous.externalMutationVersion()) {
            return Decision.EXTERNAL_MUTATION;
        }
        if (current.viewMode() != previous.viewMode() || current.editMode() != previous.editMode()) {
            return Decision.VIEW_OR_EDIT_MODE_CHANGED;
        }
        if (bits(current.appearanceSettingD()) != bits(previous.appearanceSettingD())) {
            return Decision.APPEARANCE_CHANGED;
        }
        if (current.optimizeArtMesh() != previous.optimizeArtMesh()
                || current.optimizeDeformer() != previous.optimizeDeformer()
                || current.optimizeDrawOrder() != previous.optimizeDrawOrder()
                || current.optimizeHierarchy() != previous.optimizeHierarchy()) {
            return Decision.DRAW_SETTINGS_CHANGED;
        }
        if (current.maskWarningHint() != previous.maskWarningHint()
                || current.blendModeWarningHint() != previous.blendModeWarningHint()
                || current.hideSelectedState() != previous.hideSelectedState()
                || current.highLightDeformerChild() != previous.highLightDeformerChild()) {
            return Decision.VIEW_SETTINGS_CHANGED;
        }
        if (current.updateContextB() != previous.updateContextB()
                || current.updateContextD() != previous.updateContextD()
                || current.updateContextE() != previous.updateContextE()
                || current.updateContextF() != previous.updateContextF()
                || bits(current.updateContextC()) != bits(previous.updateContextC())
                || current.updateContextView() != previous.updateContextView()
                || current.updateContextEditMode() != previous.updateContextEditMode()) {
            return Decision.UPDATE_CONTEXT_CHANGED;
        }
        if (!selectionEquals(current.updateContextSelection(), previous.updateContextSelection())) {
            return Decision.SELECTION_CHANGED;
        }
        if (!Objects.equals(current.axRenderHash(), previous.axRenderHash())) {
            return Decision.RENDER_HASH_CHANGED;
        }
        if (current.conflictPolygon() != previous.conflictPolygon()) {
            return Decision.CONFLICT_CHANGED;
        }
        if (current.updaterFlagA() != previous.updaterFlagA() || current.updaterFlagB() != previous.updaterFlagB()) {
            return Decision.UPDATER_FLAGS_CHANGED;
        }
        if (current.argAllowAnimation() != previous.argAllowAnimation()
                || current.argFormAnimation() != previous.argFormAnimation()) {
            return Decision.ARGUMENT_FLAGS_CHANGED;
        }
        return Decision.SKIP;
    }

    /**
     * Compares two selection lists element-by-element without allocating a {@link java.util.ListIterator}
     * or array copy when both lists support {@link RandomAccess}; falls back to {@link Objects#equals}
     * for non-{@link RandomAccess} lists.
     *
     * @param current the current frame's selection list, or {@code null}
     * @param previous the baseline frame's selection list, or {@code null}
     * @return {@code true} if both references are identical or contain equal elements in the same order
     */
    public static boolean selectionEquals(final List<Object> current, final List<Object> previous) {
        if (current == previous) {
            return true;
        }
        if (current == null || previous == null) {
            return false;
        }
        if (current instanceof RandomAccess && previous instanceof RandomAccess) {
            final int size = current.size();
            if (size != previous.size()) {
                return false;
            }
            for (int i = 0; i < size; i++) {
                if (!Objects.equals(current.get(i), previous.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return Objects.equals(current, previous);
    }

    /** Exact value-and-identity comparison, indexed, no tolerance, no boxing. */
    static boolean parametersEqual(final ParamSet current, final ParamSet lastUpdated) {
        final int size = current.size();
        if (size < 0 || size != lastUpdated.size()) {
            return false;
        }
        for (int i = 0; i < size; i++) {
            if (bits(current.valueAt(i)) != bits(lastUpdated.valueAt(i))) {
                return false;
            }
            if (!Objects.equals(current.idAt(i), lastUpdated.idAt(i))) {
                return false;
            }
        }
        return true;
    }

    static int bits(final float value) {
        return Float.floatToRawIntBits(value);
    }
}
