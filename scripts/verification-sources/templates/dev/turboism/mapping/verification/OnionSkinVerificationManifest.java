package dev.turboism.mapping.verification;

import java.util.Set;

/**
 * Exact-version static trust roots for Cubism onionskin selectors.
 */
public final class OnionSkinVerificationManifest {

    /** Adapter slice identifier for onionskin. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.05-onionskin.json:adapterSliceId}";
    /** Capability identifiers admitted by onionskin. */
    public static final Set<String> CAPABILITY_IDS = Set.of(
        "cubism.onionskin.settings",
        "cubism.onionskin.markers"
    );

    /** Verification record id for Cubism 5.0.00. */
    public static final String VERIFICATION_ID_5_0_00 = "${record:cubism-5.0.00-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.00. */
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.00. */
    public static final String PROFILE_ID_5_0_00 = "${record:cubism-5.0.00-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.00. */
    public static final long ARTIFACT_SIZE_5_0_00 = ReviewedHostArtifacts.CUBISM_5_0_00.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.00. */
    public static final String ARTIFACT_SHA256_5_0_00 = ReviewedHostArtifacts.CUBISM_5_0_00.sha256();

    /** Verification record id for Cubism 5.0.01. */
    public static final String VERIFICATION_ID_5_0_01 = "${record:cubism-5.0.01-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.01. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.01. */
    public static final String PROFILE_ID_5_0_01 = "${record:cubism-5.0.01-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.01. */
    public static final long ARTIFACT_SIZE_5_0_01 = ReviewedHostArtifacts.CUBISM_5_0_01.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.01. */
    public static final String ARTIFACT_SHA256_5_0_01 = ReviewedHostArtifacts.CUBISM_5_0_01.sha256();

    /** Verification record id for Cubism 5.0.02. */
    public static final String VERIFICATION_ID_5_0_02 = "${record:cubism-5.0.02-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.02. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.02. */
    public static final String PROFILE_ID_5_0_02 = "${record:cubism-5.0.02-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.02. */
    public static final long ARTIFACT_SIZE_5_0_02 = ReviewedHostArtifacts.CUBISM_5_0_02.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.02. */
    public static final String ARTIFACT_SHA256_5_0_02 = ReviewedHostArtifacts.CUBISM_5_0_02.sha256();

    /** Verification record id for Cubism 5.0.03. */
    public static final String VERIFICATION_ID_5_0_03 = "${record:cubism-5.0.03-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.03. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.03. */
    public static final String PROFILE_ID_5_0_03 = "${record:cubism-5.0.03-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.03. */
    public static final long ARTIFACT_SIZE_5_0_03 = ReviewedHostArtifacts.CUBISM_5_0_03.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.03. */
    public static final String ARTIFACT_SHA256_5_0_03 = ReviewedHostArtifacts.CUBISM_5_0_03.sha256();

    /** Verification record id for Cubism 5.0.04. */
    public static final String VERIFICATION_ID_5_0_04 = "${record:cubism-5.0.04-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.04. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.04. */
    public static final String PROFILE_ID_5_0_04 = "${record:cubism-5.0.04-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.04. */
    public static final long ARTIFACT_SIZE_5_0_04 = ReviewedHostArtifacts.CUBISM_5_0_04.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.04. */
    public static final String ARTIFACT_SHA256_5_0_04 = ReviewedHostArtifacts.CUBISM_5_0_04.sha256();

    /** Verification record id for Cubism 5.0.05. */
    public static final String VERIFICATION_ID_5_0_05 = "${record:cubism-5.0.05-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.05. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.05. */
    public static final String PROFILE_ID_5_0_05 = "${record:cubism-5.0.05-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.05. */
    public static final long ARTIFACT_SIZE_5_0_05 = ReviewedHostArtifacts.CUBISM_5_0_05.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.05. */
    public static final String ARTIFACT_SHA256_5_0_05 = ReviewedHostArtifacts.CUBISM_5_0_05.sha256();

    /** Verification record id for Cubism 5.0.06. */
    public static final String VERIFICATION_ID_5_0_06 = "${record:cubism-5.0.06-onionskin.json:verificationId}";
    /** Cubism version string for 5.0.06. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.0.06. */
    public static final String PROFILE_ID_5_0_06 = "${record:cubism-5.0.06-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.0.06. */
    public static final long ARTIFACT_SIZE_5_0_06 = ReviewedHostArtifacts.CUBISM_5_0_06.size();
    /** Audited host artifact SHA-256 for Cubism 5.0.06. */
    public static final String ARTIFACT_SHA256_5_0_06 = ReviewedHostArtifacts.CUBISM_5_0_06.sha256();

    /** Verification record id for Cubism 5.1.00. */
    public static final String VERIFICATION_ID_5_1_00 = "${record:cubism-5.1.00-onionskin.json:verificationId}";
    /** Cubism version string for 5.1.00. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.1.00. */
    public static final String PROFILE_ID_5_1_00 = "${record:cubism-5.1.00-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.1.00. */
    public static final long ARTIFACT_SIZE_5_1_00 = ReviewedHostArtifacts.CUBISM_5_1_00.size();
    /** Audited host artifact SHA-256 for Cubism 5.1.00. */
    public static final String ARTIFACT_SHA256_5_1_00 = ReviewedHostArtifacts.CUBISM_5_1_00.sha256();

    /** Verification record id for Cubism 5.1.01. */
    public static final String VERIFICATION_ID_5_1_01 = "${record:cubism-5.1.01-onionskin.json:verificationId}";
    /** Cubism version string for 5.1.01. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.1.01. */
    public static final String PROFILE_ID_5_1_01 = "${record:cubism-5.1.01-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.1.01. */
    public static final long ARTIFACT_SIZE_5_1_01 = ReviewedHostArtifacts.CUBISM_5_1_01.size();
    /** Audited host artifact SHA-256 for Cubism 5.1.01. */
    public static final String ARTIFACT_SHA256_5_1_01 = ReviewedHostArtifacts.CUBISM_5_1_01.sha256();

    /** Verification record id for Cubism 5.1.02. */
    public static final String VERIFICATION_ID_5_1_02 = "${record:cubism-5.1.02-onionskin.json:verificationId}";
    /** Cubism version string for 5.1.02. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.1.02. */
    public static final String PROFILE_ID_5_1_02 = "${record:cubism-5.1.02-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.1.02. */
    public static final long ARTIFACT_SIZE_5_1_02 = ReviewedHostArtifacts.CUBISM_5_1_02.size();
    /** Audited host artifact SHA-256 for Cubism 5.1.02. */
    public static final String ARTIFACT_SHA256_5_1_02 = ReviewedHostArtifacts.CUBISM_5_1_02.sha256();

    /** Verification record id for Cubism 5.1.03. */
    public static final String VERIFICATION_ID_5_1_03 = "${record:cubism-5.1.03-onionskin.json:verificationId}";
    /** Cubism version string for 5.1.03. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.1.03. */
    public static final String PROFILE_ID_5_1_03 = "${record:cubism-5.1.03-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.1.03. */
    public static final long ARTIFACT_SIZE_5_1_03 = ReviewedHostArtifacts.CUBISM_5_1_03.size();
    /** Audited host artifact SHA-256 for Cubism 5.1.03. */
    public static final String ARTIFACT_SHA256_5_1_03 = ReviewedHostArtifacts.CUBISM_5_1_03.sha256();

    /** Verification record id for Cubism 5.2.00. */
    public static final String VERIFICATION_ID_5_2_00 = "${record:cubism-5.2.00-onionskin.json:verificationId}";
    /** Cubism version string for 5.2.00. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.2.00. */
    public static final String PROFILE_ID_5_2_00 = "${record:cubism-5.2.00-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.2.00. */
    public static final long ARTIFACT_SIZE_5_2_00 = ReviewedHostArtifacts.CUBISM_5_2_00.size();
    /** Audited host artifact SHA-256 for Cubism 5.2.00. */
    public static final String ARTIFACT_SHA256_5_2_00 = ReviewedHostArtifacts.CUBISM_5_2_00.sha256();

    /** Verification record id for Cubism 5.2.01. */
    public static final String VERIFICATION_ID_5_2_01 = "${record:cubism-5.2.01-onionskin.json:verificationId}";
    /** Cubism version string for 5.2.01. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.2.01. */
    public static final String PROFILE_ID_5_2_01 = "${record:cubism-5.2.01-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.2.01. */
    public static final long ARTIFACT_SIZE_5_2_01 = ReviewedHostArtifacts.CUBISM_5_2_01.size();
    /** Audited host artifact SHA-256 for Cubism 5.2.01. */
    public static final String ARTIFACT_SHA256_5_2_01 = ReviewedHostArtifacts.CUBISM_5_2_01.sha256();

    /** Verification record id for Cubism 5.2.02. */
    public static final String VERIFICATION_ID_5_2_02 = "${record:cubism-5.2.02-onionskin.json:verificationId}";
    /** Cubism version string for 5.2.02. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.2.02. */
    public static final String PROFILE_ID_5_2_02 = "${record:cubism-5.2.02-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.2.02. */
    public static final long ARTIFACT_SIZE_5_2_02 = ReviewedHostArtifacts.CUBISM_5_2_02.size();
    /** Audited host artifact SHA-256 for Cubism 5.2.02. */
    public static final String ARTIFACT_SHA256_5_2_02 = ReviewedHostArtifacts.CUBISM_5_2_02.sha256();

    /** Verification record id for Cubism 5.2.03. */
    public static final String VERIFICATION_ID_5_2_03 = "${record:cubism-5.2.03-onionskin.json:verificationId}";
    /** Cubism version string for 5.2.03. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.2.03. */
    public static final String PROFILE_ID_5_2_03 = "${record:cubism-5.2.03-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.2.03. */
    public static final long ARTIFACT_SIZE_5_2_03 = ReviewedHostArtifacts.CUBISM_5_2_03.size();
    /** Audited host artifact SHA-256 for Cubism 5.2.03. */
    public static final String ARTIFACT_SHA256_5_2_03 = ReviewedHostArtifacts.CUBISM_5_2_03.sha256();

    /** Verification record id for Cubism 5.3.00. */
    public static final String VERIFICATION_ID_5_3_00 = "${record:cubism-5.3.00-onionskin.json:verificationId}";
    /** Cubism version string for 5.3.00. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.3.00. */
    public static final String PROFILE_ID_5_3_00 = "${record:cubism-5.3.00-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.3.00. */
    public static final long ARTIFACT_SIZE_5_3_00 = ReviewedHostArtifacts.CUBISM_5_3_00.size();
    /** Audited host artifact SHA-256 for Cubism 5.3.00. */
    public static final String ARTIFACT_SHA256_5_3_00 = ReviewedHostArtifacts.CUBISM_5_3_00.sha256();

    /** Verification record id for Cubism 5.3.01. */
    public static final String VERIFICATION_ID_5_3_01 = "${record:cubism-5.3.01-onionskin.json:verificationId}";
    /** Cubism version string for 5.3.01. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.3.01. */
    public static final String PROFILE_ID_5_3_01 = "${record:cubism-5.3.01-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.3.01. */
    public static final long ARTIFACT_SIZE_5_3_01 = ReviewedHostArtifacts.CUBISM_5_3_01.size();
    /** Audited host artifact SHA-256 for Cubism 5.3.01. */
    public static final String ARTIFACT_SHA256_5_3_01 = ReviewedHostArtifacts.CUBISM_5_3_01.sha256();

    /** Verification record id for Cubism 5.3.02. */
    public static final String VERIFICATION_ID_5_3_02 = "${record:cubism-5.3.02-onionskin.json:verificationId}";
    /** Cubism version string for 5.3.02. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.3.02. */
    public static final String PROFILE_ID_5_3_02 = "${record:cubism-5.3.02-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.3.02. */
    public static final long ARTIFACT_SIZE_5_3_02 = ReviewedHostArtifacts.CUBISM_5_3_02.size();
    /** Audited host artifact SHA-256 for Cubism 5.3.02. */
    public static final String ARTIFACT_SHA256_5_3_02 = ReviewedHostArtifacts.CUBISM_5_3_02.sha256();

    /** Verification record id for Cubism 5.3.03. */
    public static final String VERIFICATION_ID_5_3_03 = "${record:cubism-5.3.03-onionskin.json:verificationId}";
    /** Cubism version string for 5.3.03. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.3.03. */
    public static final String PROFILE_ID_5_3_03 = "${record:cubism-5.3.03-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.3.03. */
    public static final long ARTIFACT_SIZE_5_3_03 = ReviewedHostArtifacts.CUBISM_5_3_03.size();
    /** Audited host artifact SHA-256 for Cubism 5.3.03. */
    public static final String ARTIFACT_SHA256_5_3_03 = ReviewedHostArtifacts.CUBISM_5_3_03.sha256();

    /** Verification record id for Cubism 5.3.04. */
    public static final String VERIFICATION_ID_5_3_04 = "${record:cubism-5.3.04-onionskin.json:verificationId}";
    /** Cubism version string for 5.3.04. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.3.04. */
    public static final String PROFILE_ID_5_3_04 = "${record:cubism-5.3.04-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.3.04. */
    public static final long ARTIFACT_SIZE_5_3_04 = ReviewedHostArtifacts.CUBISM_5_3_04.size();
    /** Audited host artifact SHA-256 for Cubism 5.3.04. */
    public static final String ARTIFACT_SHA256_5_3_04 = ReviewedHostArtifacts.CUBISM_5_3_04.sha256();

    /** Verification record id for Cubism 5.3.05. */
    public static final String VERIFICATION_ID_5_3_05 = "${record:cubism-5.3.05-onionskin.json:verificationId}";
    /** Cubism version string for 5.3.05. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-onionskin.json:cubismVersion}";
    /** Host profile id for Cubism 5.3.05. */
    public static final String PROFILE_ID_5_3_05 = "${record:cubism-5.3.05-onionskin.json:profileId}";
    /** Audited host artifact size for Cubism 5.3.05. */
    public static final long ARTIFACT_SIZE_5_3_05 = ReviewedHostArtifacts.CUBISM_5_3_05.size();
    /** Audited host artifact SHA-256 for Cubism 5.3.05. */
    public static final String ARTIFACT_SHA256_5_3_05 = ReviewedHostArtifacts.CUBISM_5_3_05.sha256();

    /** Selector aliases required by onionskin. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
        "cubism.onionskin.app-setting.instance",
        "cubism.onionskin.app-setting.tool",
        "cubism.onionskin.tool-setting.onionskin",
        "cubism.onionskin.setting.preview-modeler",
        "cubism.onionskin.setting.preview-animator",
        "cubism.onionskin.setting.preview-form-animation",
        "cubism.onionskin.setting.modeling",
        "cubism.onionskin.setting.animation",
        "cubism.onionskin.setting.form-animation",
        "cubism.onionskin.preview-modeler.get",
        "cubism.onionskin.preview-modeler.set",
        "cubism.onionskin.preview-modeler.listeners",
        "cubism.onionskin.preview-animator.get",
        "cubism.onionskin.preview-animator.set",
        "cubism.onionskin.preview-animator.listeners",
        "cubism.onionskin.preview-form-animation.get",
        "cubism.onionskin.preview-form-animation.set",
        "cubism.onionskin.preview-form-animation.listeners",
        "cubism.onionskin.animation.show-while-playing.get",
        "cubism.onionskin.animation.show-while-playing.set",
        "cubism.onionskin.animation.show-in-front.get",
        "cubism.onionskin.animation.show-in-front.set",
        "cubism.onionskin.animation.target.get",
        "cubism.onionskin.animation.target.set",
        "cubism.onionskin.animation.frame-interval.get",
        "cubism.onionskin.animation.frame-interval.set",
        "cubism.onionskin.animation.before-frame",
        "cubism.onionskin.animation.after-frame",
        "cubism.onionskin.animation.offset-x.get",
        "cubism.onionskin.animation.offset-x.set",
        "cubism.onionskin.animation.offset-y.get",
        "cubism.onionskin.animation.offset-y.set",
        "cubism.onionskin.animation.after-update.field",
        "cubism.onionskin.animation.after-update.set",
        "cubism.onionskin.animation.target-enum.values",
        "cubism.onionskin.frame-side.count.get",
        "cubism.onionskin.frame-side.count.set",
        "cubism.onionskin.frame-side.color.get",
        "cubism.onionskin.frame-side.color.set",
        "cubism.onionskin.frame-side.alpha-level.get",
        "cubism.onionskin.frame-side.alpha-level.set",
        "cubism.onionskin.frame-side.after-update.field",
        "cubism.onionskin.frame-side.after-update.set",
        "cubism.onionskin.form-animation.show-while-playing.get",
        "cubism.onionskin.form-animation.show-while-playing.set",
        "cubism.onionskin.form-animation.show-in-front.get",
        "cubism.onionskin.form-animation.show-in-front.set",
        "cubism.onionskin.form-animation.before-frame",
        "cubism.onionskin.form-animation.after-frame",
        "cubism.onionskin.form-animation.offset-x.get",
        "cubism.onionskin.form-animation.offset-x.set",
        "cubism.onionskin.form-animation.offset-y.get",
        "cubism.onionskin.form-animation.offset-y.set",
        "cubism.onionskin.form-animation.after-update.field",
        "cubism.onionskin.form-animation.after-update.set",
        "cubism.onionskin.modeling.model-image-enabled.get",
        "cubism.onionskin.modeling.model-image-enabled.set",
        "cubism.onionskin.modeling.show-in-front.get",
        "cubism.onionskin.modeling.show-in-front.set",
        "cubism.onionskin.modeling.keyform-size.get",
        "cubism.onionskin.modeling.keyform-size.set",
        "cubism.onionskin.modeling.line-enabled.get",
        "cubism.onionskin.modeling.line-enabled.set",
        "cubism.onionskin.modeling.color.get",
        "cubism.onionskin.modeling.color.set",
        "cubism.onionskin.modeling.after-update.field",
        "cubism.onionskin.modeling.after-update.set",
        "cubism.onionskin.app-ctrl.instance",
        "cubism.onionskin.app-ctrl.current-document",
        "cubism.onionskin.scene-document.class",
        "cubism.onionskin.scene-document.scene-source",
        "cubism.onionskin.scene-source.scene-instances",
        "cubism.onionskin.scene-instance.class",
        "cubism.onionskin.scene-instance.current-time",
        "cubism.onionskin.scene-time.frame",
        "cubism.onionskin.scene-source.markers.get",
        "cubism.onionskin.scene-source.markers.set",
        "cubism.onionskin.scene-source.markers-locked.get",
        "cubism.onionskin.scene-source.markers-locked.set",
        "cubism.onionskin.scene-source.front-back-marker",
        "cubism.onionskin.app-ctrl.next-marker",
        "cubism.onionskin.app-ctrl.prev-marker"
    );

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        if (artifact.size() == ARTIFACT_SIZE_5_0_00
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_00)) {
            return manifest5_0_00();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_0_01
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_01)) {
            return manifest5_0_01();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_0_02
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_02)) {
            return manifest5_0_02();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_0_03
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_03)) {
            return manifest5_0_03();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_0_04
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_04)) {
            return manifest5_0_04();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_0_05
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_05)) {
            return manifest5_0_05();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_0_06
            && artifact.sha256().equals(ARTIFACT_SHA256_5_0_06)) {
            return manifest5_0_06();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_1_00
            && artifact.sha256().equals(ARTIFACT_SHA256_5_1_00)) {
            return manifest5_1_00();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_1_01
            && artifact.sha256().equals(ARTIFACT_SHA256_5_1_01)) {
            return manifest5_1_01();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_1_02
            && artifact.sha256().equals(ARTIFACT_SHA256_5_1_02)) {
            return manifest5_1_02();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_1_03
            && artifact.sha256().equals(ARTIFACT_SHA256_5_1_03)) {
            return manifest5_1_03();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_2_00
            && artifact.sha256().equals(ARTIFACT_SHA256_5_2_00)) {
            return manifest5_2_00();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_2_01
            && artifact.sha256().equals(ARTIFACT_SHA256_5_2_01)) {
            return manifest5_2_01();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_2_02
            && artifact.sha256().equals(ARTIFACT_SHA256_5_2_02)) {
            return manifest5_2_02();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_2_03
            && artifact.sha256().equals(ARTIFACT_SHA256_5_2_03)) {
            return manifest5_2_03();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_3_00
            && artifact.sha256().equals(ARTIFACT_SHA256_5_3_00)) {
            return manifest5_3_00();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_3_01
            && artifact.sha256().equals(ARTIFACT_SHA256_5_3_01)) {
            return manifest5_3_01();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_3_02
            && artifact.sha256().equals(ARTIFACT_SHA256_5_3_02)) {
            return manifest5_3_02();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_3_03
            && artifact.sha256().equals(ARTIFACT_SHA256_5_3_03)) {
            return manifest5_3_03();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_3_04
            && artifact.sha256().equals(ARTIFACT_SHA256_5_3_04)) {
            return manifest5_3_04();
        }
        if (artifact.size() == ARTIFACT_SIZE_5_3_05
            && artifact.sha256().equals(ARTIFACT_SHA256_5_3_05)) {
            return manifest5_3_05();
        }
        throw new IllegalArgumentException("host artifact is not a reviewed Cubism onionskin artifact");
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_00() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_00,
            CUBISM_VERSION_5_0_00,
            PROFILE_ID_5_0_00,
            ARTIFACT_SIZE_5_0_00,
            ARTIFACT_SHA256_5_0_00,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_01() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_01,
            CUBISM_VERSION_5_0_01,
            PROFILE_ID_5_0_01,
            ARTIFACT_SIZE_5_0_01,
            ARTIFACT_SHA256_5_0_01,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_02() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_02,
            CUBISM_VERSION_5_0_02,
            PROFILE_ID_5_0_02,
            ARTIFACT_SIZE_5_0_02,
            ARTIFACT_SHA256_5_0_02,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_03() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_03,
            CUBISM_VERSION_5_0_03,
            PROFILE_ID_5_0_03,
            ARTIFACT_SIZE_5_0_03,
            ARTIFACT_SHA256_5_0_03,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_04() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_04,
            CUBISM_VERSION_5_0_04,
            PROFILE_ID_5_0_04,
            ARTIFACT_SIZE_5_0_04,
            ARTIFACT_SHA256_5_0_04,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_05() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_05,
            CUBISM_VERSION_5_0_05,
            PROFILE_ID_5_0_05,
            ARTIFACT_SIZE_5_0_05,
            ARTIFACT_SHA256_5_0_05,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_0_06() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_0_06,
            CUBISM_VERSION_5_0_06,
            PROFILE_ID_5_0_06,
            ARTIFACT_SIZE_5_0_06,
            ARTIFACT_SHA256_5_0_06,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_1_00() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_1_00,
            CUBISM_VERSION_5_1_00,
            PROFILE_ID_5_1_00,
            ARTIFACT_SIZE_5_1_00,
            ARTIFACT_SHA256_5_1_00,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_1_01() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_1_01,
            CUBISM_VERSION_5_1_01,
            PROFILE_ID_5_1_01,
            ARTIFACT_SIZE_5_1_01,
            ARTIFACT_SHA256_5_1_01,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_1_02() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_1_02,
            CUBISM_VERSION_5_1_02,
            PROFILE_ID_5_1_02,
            ARTIFACT_SIZE_5_1_02,
            ARTIFACT_SHA256_5_1_02,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_1_03() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_1_03,
            CUBISM_VERSION_5_1_03,
            PROFILE_ID_5_1_03,
            ARTIFACT_SIZE_5_1_03,
            ARTIFACT_SHA256_5_1_03,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_2_00() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_2_00,
            CUBISM_VERSION_5_2_00,
            PROFILE_ID_5_2_00,
            ARTIFACT_SIZE_5_2_00,
            ARTIFACT_SHA256_5_2_00,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_2_01() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_2_01,
            CUBISM_VERSION_5_2_01,
            PROFILE_ID_5_2_01,
            ARTIFACT_SIZE_5_2_01,
            ARTIFACT_SHA256_5_2_01,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_2_02() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_2_02,
            CUBISM_VERSION_5_2_02,
            PROFILE_ID_5_2_02,
            ARTIFACT_SIZE_5_2_02,
            ARTIFACT_SHA256_5_2_02,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_2_03() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_2_03,
            CUBISM_VERSION_5_2_03,
            PROFILE_ID_5_2_03,
            ARTIFACT_SIZE_5_2_03,
            ARTIFACT_SHA256_5_2_03,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_3_00() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_3_00,
            CUBISM_VERSION_5_3_00,
            PROFILE_ID_5_3_00,
            ARTIFACT_SIZE_5_3_00,
            ARTIFACT_SHA256_5_3_00,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_3_01() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_3_01,
            CUBISM_VERSION_5_3_01,
            PROFILE_ID_5_3_01,
            ARTIFACT_SIZE_5_3_01,
            ARTIFACT_SHA256_5_3_01,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_3_02() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_3_02,
            CUBISM_VERSION_5_3_02,
            PROFILE_ID_5_3_02,
            ARTIFACT_SIZE_5_3_02,
            ARTIFACT_SHA256_5_3_02,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_3_03() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_3_03,
            CUBISM_VERSION_5_3_03,
            PROFILE_ID_5_3_03,
            ARTIFACT_SIZE_5_3_03,
            ARTIFACT_SHA256_5_3_03,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_3_04() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_3_04,
            CUBISM_VERSION_5_3_04,
            PROFILE_ID_5_3_04,
            ARTIFACT_SIZE_5_3_04,
            ARTIFACT_SHA256_5_3_04,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private static PinnedVerifiedResolverWorkflow.Manifest manifest5_3_05() {
        return new PinnedVerifiedResolverWorkflow.Manifest(
            VERIFICATION_ID_5_3_05,
            CUBISM_VERSION_5_3_05,
            PROFILE_ID_5_3_05,
            ARTIFACT_SIZE_5_3_05,
            ARTIFACT_SHA256_5_3_05,
            ADAPTER_SLICE_ID,
            CAPABILITY_IDS,
            REQUIRED_ALIASES
        );
    }

    private OnionSkinVerificationManifest() {}
}
