package dev.turboism.mapping.verification;

import dev.turboism.internal.ReviewedVersions;
import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism deformer lifecycle selector evidence
 * (warp reshape, rotation parameter addition, auto-create deformers, original shape
 * restore/update/delete, and smart warp expansion).
 *
 * <p>Each supported Cubism version is declared as its own {@link ReviewedSliceRecord}; every other
 * artifact fails closed. Version-gated operations (5.1.00+ auto-create, 5.2.00+ original shape,
 * 5.3.00+ smart warp expansion) are checked via {@link VerifiedMemberResolver#hasAlias(String)} at
 * call time so unsupported releases fail closed without mutating model state or Undo history.</p>
 */
public final class DeformerLifecycleVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-deformer-lifecycle.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-deformer-lifecycle.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-deformer-lifecycle.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-deformer-lifecycle.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-deformer-lifecycle.json:profileId}");

    private static final List<ReviewedSliceRecord> RECORDS = List.of(
            RECORD_5_0_00,
            RECORD_5_0_01,
            RECORD_5_0_02,
            RECORD_5_0_03,
            RECORD_5_0_04,
            RECORD_5_0_05,
            RECORD_5_0_06,
            RECORD_5_1_00,
            RECORD_5_1_01,
            RECORD_5_1_02,
            RECORD_5_1_03,
            RECORD_5_2_00,
            RECORD_5_2_01,
            RECORD_5_2_02,
            RECORD_5_2_03,
            RECORD_5_3_00,
            RECORD_5_3_01,
            RECORD_5_3_02,
            RECORD_5_3_03,
            RECORD_5_3_04,
            RECORD_5_3_05);

    /** Adapter slice identity for the deformer-lifecycle family. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.05-deformer-lifecycle.json:adapterSliceId}";

    /** Base capabilities exposed by all reviewed releases (5.0.00+). */
    public static final Set<String> CAPABILITY_IDS = Set.of(
            "cubism.deformer.lifecycle.reshape",
            "cubism.deformer.lifecycle.rotation-param",
            "cubism.deformer.lifecycle.delete-and-reflect");

    /** Base selector aliases every reviewed version (5.0.00+) must authorise in full. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.deformer-lifecycle.warp-deformer.class",
            "cubism.deformer-lifecycle.warp-deformer.current-keyform",
            "cubism.deformer-lifecycle.warp-deformer.bezier-controller-cache",
            "cubism.deformer-lifecycle.warp-deformer.handler",
            "cubism.deformer-lifecycle.warp-deformer-handler.class",
            "cubism.deformer-lifecycle.warp-deformer-handler.create-undo-keyform",
            "cubism.deformer-lifecycle.warp-reshape.helper.class",
            "cubism.deformer-lifecycle.warp-reshape.helper.instance",
            "cubism.deformer-lifecycle.warp-reshape.helper.reshape",
            "cubism.deformer-lifecycle.param-utils.class",
            "cubism.deformer-lifecycle.param-utils.instance",
            "cubism.deformer-lifecycle.model-handler.class",
            "cubism.deformer-lifecycle.model-handler.delete-and-reflect",
            "cubism.deformer-lifecycle.model-handler.undo-add-or-remove-deformer.class",
            "cubism.deformer-lifecycle.deformer-helper.class",
            "cubism.deformer-lifecycle.deformer-helper.instance",
            "cubism.deformer-lifecycle.deformer-helper.delete-and-reflect");

    /** Selector aliases for selection-free deformer delete-and-reflect on Cubism 5.0.00+. */
    public static final Set<String> DELETE_AND_REFLECT_ALIASES = Set.of(
            "cubism.deformer-lifecycle.model-handler.class",
            "cubism.deformer-lifecycle.model-handler.delete-and-reflect",
            "cubism.deformer-lifecycle.model-handler.undo-add-or-remove-deformer.class",
            "cubism.deformer-lifecycle.deformer-helper.class",
            "cubism.deformer-lifecycle.deformer-helper.instance",
            "cubism.deformer-lifecycle.deformer-helper.delete-and-reflect");

    /** Selector alias for ModelHandler empty-deformer cleanup by GUID on Cubism 5.1.00+. */
    public static final Set<String> DELETE_EMPTY_DEFORMER_V51_ALIASES =
            Set.of("cubism.deformer-lifecycle.model-handler.delete-empty-deformer-v51");

    /** Selector alias for 6-argument rotation-parameter addition on Cubism 5.0.00-5.2.03. */
    public static final Set<String> ROTATION_PARAM_V50_ALIASES =
            Set.of("cubism.deformer-lifecycle.param-utils.add-rotation-param-v50");

    /** Selector alias for 7-argument rotation-parameter addition on Cubism 5.3.00+. */
    public static final Set<String> ROTATION_PARAM_V53_ALIASES =
            Set.of("cubism.deformer-lifecycle.param-utils.add-rotation-param-v53");

    /** Selector aliases for Auto-Create Deformers on Cubism 5.1.00+. */
    public static final Set<String> AUTO_CREATE_ALIASES = Set.of(
            "cubism.deformer-lifecycle.auto-create.creator.class",
            "cubism.deformer-lifecycle.auto-create.creator.init",
            "cubism.deformer-lifecycle.auto-create.creator.execute",
            "cubism.deformer-lifecycle.auto-create.slot.class",
            "cubism.deformer-lifecycle.auto-create.slot.value-of");

    /** Selector aliases for Deformer Original Shape operations on Cubism 5.2.00+. */
    public static final Set<String> ORIGINAL_SHAPE_ALIASES = Set.of(
            "cubism.deformer-lifecycle.original-shape.helper.class",
            "cubism.deformer-lifecycle.original-shape.helper.instance",
            "cubism.deformer-lifecycle.original-shape.helper.find",
            "cubism.deformer-lifecycle.original-shape.helper.update",
            "cubism.deformer-lifecycle.original-shape.helper.delete",
            "cubism.deformer-lifecycle.original-shape.helper.restore",
            "cubism.deformer-lifecycle.original-shape.base.class",
            "cubism.deformer-lifecycle.original-shape.base.positions",
            "cubism.deformer-lifecycle.original-shape.base.last-updated-time",
            "cubism.deformer-lifecycle.original-shape.base.auto-refresh",
            "cubism.deformer-lifecycle.original-shape.base.set-auto-refresh",
            "cubism.deformer-lifecycle.original-shape.base.lock-auto-refresh",
            "cubism.deformer-lifecycle.original-shape.base.creation-method",
            "cubism.deformer-lifecycle.original-shape.base.is-available",
            "cubism.deformer-lifecycle.original-shape.warp.class",
            "cubism.deformer-lifecycle.original-shape.warp.col",
            "cubism.deformer-lifecycle.original-shape.warp.row",
            "cubism.deformer-lifecycle.original-shape.rotation.class",
            "cubism.deformer-lifecycle.original-shape.rotation.base-angle",
            "cubism.deformer-lifecycle.original-shape.rotation.global-angle",
            "cubism.deformer-lifecycle.original-shape.rotation.global-scale",
            "cubism.deformer-lifecycle.original-shape.rotation.circle-radius-times-scale",
            "cubism.deformer-lifecycle.original-shape.rotation.handle-length",
            "cubism.deformer-lifecycle.original-shape.rotation.reflect-x",
            "cubism.deformer-lifecycle.original-shape.rotation.reflect-y",
            "cubism.deformer-lifecycle.original-shape.undo.class",
            "cubism.deformer-lifecycle.original-shape.undo.init",
            "cubism.deformer-lifecycle.original-shape.extension.class",
            "cubism.deformer-lifecycle.original-shape.extension.get-original-shape");

    /** Selector aliases for Smart Warp Expansion on Cubism 5.3.00+. */
    public static final Set<String> SMART_EXPAND_ALIASES = Set.of(
            "cubism.deformer-lifecycle.smart-expand.helper.class",
            "cubism.deformer-lifecycle.smart-expand.helper.instance",
            "cubism.deformer-lifecycle.smart-expand.helper.expand");

    private static final Set<ReviewedSliceRecord> RECORDS_5_0 = Set.of(
            RECORD_5_0_00, RECORD_5_0_01, RECORD_5_0_02, RECORD_5_0_03, RECORD_5_0_04, RECORD_5_0_05, RECORD_5_0_06);

    private static final Set<ReviewedSliceRecord> RECORDS_5_1 =
            Set.of(RECORD_5_1_00, RECORD_5_1_01, RECORD_5_1_02, RECORD_5_1_03);

    private static final Set<ReviewedSliceRecord> RECORDS_5_2 =
            Set.of(RECORD_5_2_00, RECORD_5_2_01, RECORD_5_2_02, RECORD_5_2_03);

    /**
     * Reviewed exact Cubism versions this deformer-lifecycle trust root can serve.
     *
     * @return the reviewed Cubism Editor versions covered by this manifest
     */
    public static Set<String> reviewedCubismVersions() {
        return ReviewedVersions.since("5.0.00");
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "deformer-lifecycle");
        final java.util.LinkedHashSet<String> capabilities = new java.util.LinkedHashSet<>(CAPABILITY_IDS);
        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);
        if (RECORDS_5_0.contains(record)) {
            aliases.addAll(ROTATION_PARAM_V50_ALIASES);
        } else if (RECORDS_5_1.contains(record)) {
            capabilities.add("cubism.deformer.lifecycle.auto-create");
            aliases.addAll(ROTATION_PARAM_V50_ALIASES);
            aliases.addAll(AUTO_CREATE_ALIASES);
            aliases.addAll(DELETE_EMPTY_DEFORMER_V51_ALIASES);
        } else if (RECORDS_5_2.contains(record)) {
            capabilities.add("cubism.deformer.lifecycle.auto-create");
            capabilities.add("cubism.deformer.lifecycle.original-shape");
            aliases.addAll(ROTATION_PARAM_V50_ALIASES);
            aliases.addAll(AUTO_CREATE_ALIASES);
            aliases.addAll(ORIGINAL_SHAPE_ALIASES);
            aliases.addAll(DELETE_EMPTY_DEFORMER_V51_ALIASES);
        } else {
            capabilities.add("cubism.deformer.lifecycle.auto-create");
            capabilities.add("cubism.deformer.lifecycle.original-shape");
            capabilities.add("cubism.deformer.lifecycle.smart-expand");
            aliases.addAll(ROTATION_PARAM_V53_ALIASES);
            aliases.addAll(AUTO_CREATE_ALIASES);
            aliases.addAll(ORIGINAL_SHAPE_ALIASES);
            aliases.addAll(SMART_EXPAND_ALIASES);
            aliases.addAll(DELETE_EMPTY_DEFORMER_V51_ALIASES);
        }
        return record.toManifest(ADAPTER_SLICE_ID, Set.copyOf(capabilities), Set.copyOf(aliases));
    }

    private DeformerLifecycleVerificationManifest() {}
}
