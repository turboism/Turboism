package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.CubismVersionAdapter;
import dev.turboism.mapping.verification.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from
 * {@code target-classes/animation-parameter-bookmark.json} via {@link CubismVersionAdapter}.
 *
 * <p>Externalizes all Animator parameter bookmark class and member names, including the
 * {@code IParameterBookmarkHolder#getLabelHandler()} return type split between older and newer
 * reviewed Cubism Editor releases.</p>
 */
final class AnimationParameterBookmarkHostProfile {

    static final String TABLE = "animation-parameter-bookmark";

    private static final CubismVersionAdapter<AnimationParameterBookmarkHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, AnimationParameterBookmarkHostProfile::new);

    private final String version;
    private final String labelSetClass;
    private final String labelSetOwnerGetter;
    private final String labelSetLabelsGetter;
    private final String bookmarkLabelClass;
    private final String bookmarkGroupLabelClass;
    private final String carrierTrackSetClass;
    private final String carrierTrackSetSortedTrackGetter;
    private final String carrierTrackSetKeyObjectListGetter;
    private final String carrierTrackSetAllKeyObjectListGetter;
    private final String carrierTrackSetAddTrackMethod;
    private final String carrierTrackSetRemoveTrackMethod;
    private final String carrierTrackSetTrackChangeOrderMethod;
    private final String carrierTrackSetAddKeyObjectMethod;
    private final String carrierTrackSetRemoveKeyObjectMethod;
    private final String carrierTrackSetKeyObjectChangeOrderMethod;
    private final String carrierTrackSetContainsMethod;
    private final String controllerClass;
    private final String controllerUpdateMethod;
    private final String keyObjectClass;
    private final String keyObjectDeepCopyMethod;
    private final String keyObjectIsSameParamListMethod;
    private final String holderClass;
    private final String holderLabelHandlerGetter;
    private final String labelHandlerClass;
    private final String labelHandlerEntryClass;
    private final String labelHandlerHolderGetter;
    private final String labelHandlerEntriesGetter;
    private final String labelHandlerModelSourceGetter;
    private final String labelHandlerTrackGuidsGetter;
    private final String labelHandlerNameGetter;
    private final String labelHandlerApplyUndoMethod;
    private final String labelHandlerContainsEntryMethod;
    private final String sceneSourceClass;
    private final String sceneSourceCarrierTrackSetGetter;
    private final String modelTrackClass;
    private final String modelTrackLabelSetGetter;
    private final String moc3TrackClass;
    private final String moc3TrackLabelSetGetter;
    private final String sceneViewContextClass;
    private final String sceneViewContextControllerGetter;
    private final String pointClass;
    private final String copyContextClass;

    private AnimationParameterBookmarkHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> all = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.labelSetClass = facts.value("labelSetClass");
        this.labelSetOwnerGetter = facts.value("labelSetOwnerGetter");
        this.labelSetLabelsGetter = facts.value("labelSetLabelsGetter");
        this.bookmarkLabelClass = facts.value("bookmarkLabelClass");
        this.bookmarkGroupLabelClass = facts.value("bookmarkGroupLabelClass");
        this.carrierTrackSetClass = facts.value("carrierTrackSetClass");
        this.carrierTrackSetSortedTrackGetter = facts.value("carrierTrackSetSortedTrackGetter");
        this.carrierTrackSetKeyObjectListGetter = facts.value("carrierTrackSetKeyObjectListGetter");
        this.carrierTrackSetAllKeyObjectListGetter = facts.value("carrierTrackSetAllKeyObjectListGetter");
        this.carrierTrackSetAddTrackMethod = facts.value("carrierTrackSetAddTrackMethod");
        this.carrierTrackSetRemoveTrackMethod = facts.value("carrierTrackSetRemoveTrackMethod");
        this.carrierTrackSetTrackChangeOrderMethod = facts.value("carrierTrackSetTrackChangeOrderMethod");
        this.carrierTrackSetAddKeyObjectMethod = facts.value("carrierTrackSetAddKeyObjectMethod");
        this.carrierTrackSetRemoveKeyObjectMethod = facts.value("carrierTrackSetRemoveKeyObjectMethod");
        this.carrierTrackSetKeyObjectChangeOrderMethod = facts.value("carrierTrackSetKeyObjectChangeOrderMethod");
        this.carrierTrackSetContainsMethod = facts.value("carrierTrackSetContainsMethod");
        this.controllerClass = facts.value("controllerClass");
        this.controllerUpdateMethod = facts.value("controllerUpdateMethod");
        this.keyObjectClass = facts.value("keyObjectClass");
        this.keyObjectDeepCopyMethod = facts.value("keyObjectDeepCopyMethod");
        this.keyObjectIsSameParamListMethod = facts.value("keyObjectIsSameParamListMethod");
        this.holderClass = facts.value("holderClass");
        this.holderLabelHandlerGetter = facts.value("holderLabelHandlerGetter");
        this.labelHandlerClass = all.get("labelHandlerClass");
        this.labelHandlerEntryClass = all.get("labelHandlerEntryClass");
        this.labelHandlerHolderGetter = facts.value("labelHandlerHolderGetter");
        this.labelHandlerEntriesGetter = facts.value("labelHandlerEntriesGetter");
        this.labelHandlerModelSourceGetter = facts.value("labelHandlerModelSourceGetter");
        this.labelHandlerTrackGuidsGetter = facts.value("labelHandlerTrackGuidsGetter");
        this.labelHandlerNameGetter = facts.value("labelHandlerNameGetter");
        this.labelHandlerApplyUndoMethod = facts.value("labelHandlerApplyUndoMethod");
        this.labelHandlerContainsEntryMethod = facts.value("labelHandlerContainsEntryMethod");
        this.sceneSourceClass = facts.value("sceneSourceClass");
        this.sceneSourceCarrierTrackSetGetter = facts.value("sceneSourceCarrierTrackSetGetter");
        this.modelTrackClass = facts.value("modelTrackClass");
        this.modelTrackLabelSetGetter = facts.value("modelTrackLabelSetGetter");
        this.moc3TrackClass = facts.value("moc3TrackClass");
        this.moc3TrackLabelSetGetter = facts.value("moc3TrackLabelSetGetter");
        this.sceneViewContextClass = facts.value("sceneViewContextClass");
        this.sceneViewContextControllerGetter = facts.value("sceneViewContextControllerGetter");
        this.pointClass = facts.value("pointClass");
        this.copyContextClass = facts.value("copyContextClass");
    }

    /**
     * Resolves the reviewed host profile for a Cubism version.
     *
     * @param cubismVersion reviewed Cubism Editor version string
     * @return optional host profile when the version is reviewed
     */
    public static Optional<AnimationParameterBookmarkHostProfile> forVersion(final String cubismVersion) {
        return ADAPTER.forReviewedVersion(cubismVersion);
    }

    /**
     * Returns all reviewed Cubism versions covered by this host table.
     *
     * @return immutable set of reviewed version strings
     */
    public static Set<String> reviewedVersions() {
        return Set.copyOf(ADAPTER.supportedVersions());
    }

    public String version() {
        return version;
    }

    public String labelSetClass() {
        return labelSetClass;
    }

    public String labelSetOwnerGetter() {
        return labelSetOwnerGetter;
    }

    public String labelSetLabelsGetter() {
        return labelSetLabelsGetter;
    }

    public String bookmarkLabelClass() {
        return bookmarkLabelClass;
    }

    public String bookmarkGroupLabelClass() {
        return bookmarkGroupLabelClass;
    }

    public String carrierTrackSetClass() {
        return carrierTrackSetClass;
    }

    public String carrierTrackSetSortedTrackGetter() {
        return carrierTrackSetSortedTrackGetter;
    }

    public String carrierTrackSetKeyObjectListGetter() {
        return carrierTrackSetKeyObjectListGetter;
    }

    public String carrierTrackSetAllKeyObjectListGetter() {
        return carrierTrackSetAllKeyObjectListGetter;
    }

    public String carrierTrackSetAddTrackMethod() {
        return carrierTrackSetAddTrackMethod;
    }

    public String carrierTrackSetRemoveTrackMethod() {
        return carrierTrackSetRemoveTrackMethod;
    }

    public String carrierTrackSetTrackChangeOrderMethod() {
        return carrierTrackSetTrackChangeOrderMethod;
    }

    public String carrierTrackSetAddKeyObjectMethod() {
        return carrierTrackSetAddKeyObjectMethod;
    }

    public String carrierTrackSetRemoveKeyObjectMethod() {
        return carrierTrackSetRemoveKeyObjectMethod;
    }

    public String carrierTrackSetKeyObjectChangeOrderMethod() {
        return carrierTrackSetKeyObjectChangeOrderMethod;
    }

    public String carrierTrackSetContainsMethod() {
        return carrierTrackSetContainsMethod;
    }

    public String controllerClass() {
        return controllerClass;
    }

    public String controllerUpdateMethod() {
        return controllerUpdateMethod;
    }

    public String keyObjectClass() {
        return keyObjectClass;
    }

    public String keyObjectDeepCopyMethod() {
        return keyObjectDeepCopyMethod;
    }

    public String keyObjectIsSameParamListMethod() {
        return keyObjectIsSameParamListMethod;
    }

    public String holderClass() {
        return holderClass;
    }

    public String holderLabelHandlerGetter() {
        return holderLabelHandlerGetter;
    }

    public String labelHandlerClass() {
        return labelHandlerClass;
    }

    public String labelHandlerEntryClass() {
        return labelHandlerEntryClass;
    }

    public String labelHandlerHolderGetter() {
        return labelHandlerHolderGetter;
    }

    public String labelHandlerEntriesGetter() {
        return labelHandlerEntriesGetter;
    }

    public String labelHandlerModelSourceGetter() {
        return labelHandlerModelSourceGetter;
    }

    public String labelHandlerTrackGuidsGetter() {
        return labelHandlerTrackGuidsGetter;
    }

    public String labelHandlerNameGetter() {
        return labelHandlerNameGetter;
    }

    public String labelHandlerApplyUndoMethod() {
        return labelHandlerApplyUndoMethod;
    }

    public String labelHandlerContainsEntryMethod() {
        return labelHandlerContainsEntryMethod;
    }

    public String sceneSourceClass() {
        return sceneSourceClass;
    }

    public String sceneSourceCarrierTrackSetGetter() {
        return sceneSourceCarrierTrackSetGetter;
    }

    public String modelTrackClass() {
        return modelTrackClass;
    }

    public String modelTrackLabelSetGetter() {
        return modelTrackLabelSetGetter;
    }

    public String moc3TrackClass() {
        return moc3TrackClass;
    }

    public String moc3TrackLabelSetGetter() {
        return moc3TrackLabelSetGetter;
    }

    public String sceneViewContextClass() {
        return sceneViewContextClass;
    }

    public String sceneViewContextControllerGetter() {
        return sceneViewContextControllerGetter;
    }

    public String pointClass() {
        return pointClass;
    }

    public String copyContextClass() {
        return copyContextClass;
    }
}
