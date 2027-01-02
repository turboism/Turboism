package dev.turboism.adapter.cubism.editor.ow;

import dev.turboism.mapping.verification.compat.CubismVersionAdapter;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from {@code target-classes/ow-userdata.json}
 * via {@link CubismVersionAdapter}.
 */
final class OwUserDataHostProfile {

    static final String TABLE = "ow-userdata";
    static final String GEN_V1 = "v1";
    static final String GEN_V2 = "v2";

    private static final CubismVersionAdapter<OwUserDataHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, OwUserDataHostProfile::new);

    private final String version;
    private final String generation;
    private final String projectClass;
    private final String projectAppProjectGetter;
    private final String projectDirtySetter;
    private final String appProjectClass;
    private final String appProjectUserDataHolderGetter;
    private final String appProjectImportUserDataMethod;
    private final String appProjectUnloadUserDataMethod;
    private final String userDataHolderClass;
    private final String userDataHolderEntryGetter;
    private final String userDataEntryClass;
    private final String userDataEntryFileGetter;
    private final String userDataEntryListGetter;
    private final String userDataItemClass;
    private final String userDataItemTargetTypeGetter;
    private final String userDataItemTargetIdGetter;
    private final String userDataItemValueGetter;
    private final String userDataWidgetClass;
    private final String v1ProjectUserDataGetter;
    private final String v1ProjectUserDataSetter;
    private final String v1UserDataClass;
    private final String v1UserDataJsonGetter;
    private final String v1UserDataDeleteMethod;
    private final String v1UserDataInitMethod;
    private final String v1UserDataJsonClass;
    private final String v1UserDataJsonCompanionField;
    private final String v1UserDataJsonLoadMethod;
    private final String v1UserDataJsonFileGetter;
    private final String v1UserDataJsonParsedGetter;
    private final String v1UserDataParsedListField;
    private final String v1UserDataItemTargetField;
    private final String v1UserDataItemIdField;
    private final String v1UserDataItemValueField;

    private OwUserDataHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        final Map<String, String> all = ReviewedResourceTable.values(TABLE, facts.version());
        this.version = facts.version();
        this.generation = facts.value("generation");
        this.projectClass = facts.value("projectClass");
        this.projectAppProjectGetter = all.get("projectAppProjectGetter");
        this.projectDirtySetter = facts.value("projectDirtySetter");
        this.appProjectClass = all.get("appProjectClass");
        this.appProjectUserDataHolderGetter = all.get("appProjectUserDataHolderGetter");
        this.appProjectImportUserDataMethod = all.get("appProjectImportUserDataMethod");
        this.appProjectUnloadUserDataMethod = all.get("appProjectUnloadUserDataMethod");
        this.userDataHolderClass = all.get("userDataHolderClass");
        this.userDataHolderEntryGetter = all.get("userDataHolderEntryGetter");
        this.userDataEntryClass = all.get("userDataEntryClass");
        this.userDataEntryFileGetter = all.get("userDataEntryFileGetter");
        this.userDataEntryListGetter = all.get("userDataEntryListGetter");
        this.userDataItemClass = all.get("userDataItemClass");
        this.userDataItemTargetTypeGetter = all.get("userDataItemTargetTypeGetter");
        this.userDataItemTargetIdGetter = all.get("userDataItemTargetIdGetter");
        this.userDataItemValueGetter = all.get("userDataItemValueGetter");
        this.userDataWidgetClass = facts.value("userDataWidgetClass");
        this.v1ProjectUserDataGetter = all.get("v1ProjectUserDataGetter");
        this.v1ProjectUserDataSetter = all.get("v1ProjectUserDataSetter");
        this.v1UserDataClass = all.get("v1UserDataClass");
        this.v1UserDataJsonGetter = all.get("v1UserDataJsonGetter");
        this.v1UserDataDeleteMethod = all.get("v1UserDataDeleteMethod");
        this.v1UserDataInitMethod = all.get("v1UserDataInitMethod");
        this.v1UserDataJsonClass = all.get("v1UserDataJsonClass");
        this.v1UserDataJsonCompanionField = all.get("v1UserDataJsonCompanionField");
        this.v1UserDataJsonLoadMethod = all.get("v1UserDataJsonLoadMethod");
        this.v1UserDataJsonFileGetter = all.get("v1UserDataJsonFileGetter");
        this.v1UserDataJsonParsedGetter = all.get("v1UserDataJsonParsedGetter");
        this.v1UserDataParsedListField = all.get("v1UserDataParsedListField");
        this.v1UserDataItemTargetField = all.get("v1UserDataItemTargetField");
        this.v1UserDataItemIdField = all.get("v1UserDataItemIdField");
        this.v1UserDataItemValueField = all.get("v1UserDataItemValueField");
    }

    static Optional<OwUserDataHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static OwUserDataHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "OW UserData host profile is not reviewed for version: " + version));
    }

    static Set<String> reviewedVersions() {
        return Set.copyOf(ADAPTER.supportedVersions());
    }

    String version() {
        return version;
    }

    boolean isV1() {
        return GEN_V1.equals(generation);
    }

    boolean isV2() {
        return GEN_V2.equals(generation);
    }

    String projectClass() {
        return projectClass;
    }

    String projectAppProjectGetter() {
        return projectAppProjectGetter;
    }

    String projectDirtySetter() {
        return projectDirtySetter;
    }

    String appProjectClass() {
        return appProjectClass;
    }

    String appProjectUserDataHolderGetter() {
        return appProjectUserDataHolderGetter;
    }

    String appProjectImportUserDataMethod() {
        return appProjectImportUserDataMethod;
    }

    String appProjectUnloadUserDataMethod() {
        return appProjectUnloadUserDataMethod;
    }

    String userDataHolderClass() {
        return userDataHolderClass;
    }

    String userDataHolderEntryGetter() {
        return userDataHolderEntryGetter;
    }

    String userDataEntryClass() {
        return userDataEntryClass;
    }

    String userDataEntryFileGetter() {
        return userDataEntryFileGetter;
    }

    String userDataEntryListGetter() {
        return userDataEntryListGetter;
    }

    String userDataItemClass() {
        return userDataItemClass;
    }

    String userDataItemTargetTypeGetter() {
        return userDataItemTargetTypeGetter;
    }

    String userDataItemTargetIdGetter() {
        return userDataItemTargetIdGetter;
    }

    String userDataItemValueGetter() {
        return userDataItemValueGetter;
    }

    String userDataWidgetClass() {
        return userDataWidgetClass;
    }

    String v1ProjectUserDataGetter() {
        return v1ProjectUserDataGetter;
    }

    String v1ProjectUserDataSetter() {
        return v1ProjectUserDataSetter;
    }

    String v1UserDataClass() {
        return v1UserDataClass;
    }

    String v1UserDataJsonGetter() {
        return v1UserDataJsonGetter;
    }

    String v1UserDataDeleteMethod() {
        return v1UserDataDeleteMethod;
    }

    String v1UserDataInitMethod() {
        return v1UserDataInitMethod;
    }

    String v1UserDataJsonClass() {
        return v1UserDataJsonClass;
    }

    String v1UserDataJsonCompanionField() {
        return v1UserDataJsonCompanionField;
    }

    String v1UserDataJsonLoadMethod() {
        return v1UserDataJsonLoadMethod;
    }

    String v1UserDataJsonFileGetter() {
        return v1UserDataJsonFileGetter;
    }

    String v1UserDataJsonParsedGetter() {
        return v1UserDataJsonParsedGetter;
    }

    String v1UserDataParsedListField() {
        return v1UserDataParsedListField;
    }

    String v1UserDataItemTargetField() {
        return v1UserDataItemTargetField;
    }

    String v1UserDataItemIdField() {
        return v1UserDataItemIdField;
    }

    String v1UserDataItemValueField() {
        return v1UserDataItemValueField;
    }
}
