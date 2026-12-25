package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.CubismVersionAdapter;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable per-version host symbol profile loaded from {@code target-classes/ow-hitarea.json}
 * via {@link CubismVersionAdapter}.
 */
final class OwHitAreaHostProfile {

    static final String TABLE = "ow-hitarea";

    private static final CubismVersionAdapter<OwHitAreaHostProfile> ADAPTER =
            CubismVersionAdapter.ofFullRuntimeTable(TABLE, OwHitAreaHostProfile::new);

    private final String version;
    private final String generation;
    private final String projectClass;
    private final String projectModelGetter;
    private final String projectDirtySetter;
    private final String modelBaseClass;
    private final String modelSdkClass;
    private final String modelHitAreasGetter;
    private final String modelSdkModelGetter;
    private final String modelUpdateMethod;
    private final String coreModelClass;
    private final String coreModelDrawableViewsGetter;
    private final String coreModelFindDrawableMethod;
    private final String drawableViewClass;
    private final String drawableViewIdGetter;
    private final String hitAreaBaseClass;
    private final String hitAreaSdkClass;
    private final String hitAreaIdGetter;
    private final String hitAreaNameGetter;
    private final String hitAreaNameSetter;
    private final String hitAreaDrawableGetter;
    private final String hitAreaInitMethod;
    private final String hitAreaSettingClass;
    private final String hitAreaSettingWidgetClass;

    private OwHitAreaHostProfile(final CubismVersionAdapter.VersionFacts facts) {
        this.version = facts.version();
        this.generation = facts.value("generation");
        this.projectClass = facts.value("projectClass");
        this.projectModelGetter = facts.value("projectModelGetter");
        this.projectDirtySetter = facts.value("projectDirtySetter");
        this.modelBaseClass = facts.value("modelBaseClass");
        this.modelSdkClass = facts.value("modelSdkClass");
        this.modelHitAreasGetter = facts.value("modelHitAreasGetter");
        this.modelSdkModelGetter = facts.value("modelSdkModelGetter");
        this.modelUpdateMethod = facts.value("modelUpdateMethod");
        this.coreModelClass = facts.value("coreModelClass");
        this.coreModelDrawableViewsGetter = facts.value("coreModelDrawableViewsGetter");
        this.coreModelFindDrawableMethod = facts.value("coreModelFindDrawableMethod");
        this.drawableViewClass = facts.value("drawableViewClass");
        this.drawableViewIdGetter = facts.value("drawableViewIdGetter");
        this.hitAreaBaseClass = facts.value("hitAreaBaseClass");
        this.hitAreaSdkClass = facts.value("hitAreaSdkClass");
        this.hitAreaIdGetter = facts.value("hitAreaIdGetter");
        this.hitAreaNameGetter = facts.value("hitAreaNameGetter");
        this.hitAreaNameSetter = facts.value("hitAreaNameSetter");
        this.hitAreaDrawableGetter = facts.value("hitAreaDrawableGetter");
        this.hitAreaInitMethod = facts.value("hitAreaInitMethod");
        this.hitAreaSettingClass = facts.value("hitAreaSettingClass");
        this.hitAreaSettingWidgetClass = facts.value("hitAreaSettingWidgetClass");
    }

    static Optional<OwHitAreaHostProfile> forVersion(final String version) {
        return ADAPTER.forReviewedVersion(version);
    }

    static OwHitAreaHostProfile requireVersion(final String version) {
        return forVersion(version)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "OW HitArea host profile is not reviewed for version: " + version));
    }

    static Set<String> reviewedVersions() {
        return Set.copyOf(ADAPTER.supportedVersions());
    }

    String version() {
        return version;
    }

    String generation() {
        return generation;
    }

    String projectClass() {
        return projectClass;
    }

    String projectModelGetter() {
        return projectModelGetter;
    }

    String projectDirtySetter() {
        return projectDirtySetter;
    }

    String modelBaseClass() {
        return modelBaseClass;
    }

    String modelSdkClass() {
        return modelSdkClass;
    }

    String modelHitAreasGetter() {
        return modelHitAreasGetter;
    }

    String modelSdkModelGetter() {
        return modelSdkModelGetter;
    }

    String modelUpdateMethod() {
        return modelUpdateMethod;
    }

    String coreModelClass() {
        return coreModelClass;
    }

    String coreModelDrawableViewsGetter() {
        return coreModelDrawableViewsGetter;
    }

    String coreModelFindDrawableMethod() {
        return coreModelFindDrawableMethod;
    }

    String drawableViewClass() {
        return drawableViewClass;
    }

    String drawableViewIdGetter() {
        return drawableViewIdGetter;
    }

    String hitAreaBaseClass() {
        return hitAreaBaseClass;
    }

    String hitAreaSdkClass() {
        return hitAreaSdkClass;
    }

    String hitAreaIdGetter() {
        return hitAreaIdGetter;
    }

    String hitAreaNameGetter() {
        return hitAreaNameGetter;
    }

    String hitAreaNameSetter() {
        return hitAreaNameSetter;
    }

    String hitAreaDrawableGetter() {
        return hitAreaDrawableGetter;
    }

    String hitAreaInitMethod() {
        return hitAreaInitMethod;
    }

    String hitAreaSettingClass() {
        return hitAreaSettingClass;
    }

    String hitAreaSettingWidgetClass() {
        return hitAreaSettingWidgetClass;
    }
}
