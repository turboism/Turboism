package dev.turboism.mapping.verification;

import dev.turboism.internal.ReviewedVersions;
import java.util.List;
import java.util.Set;

/**
 * Runtime trust root for the reviewed Cubism Swing {@code UndoManager} ingress and
 * tiered sub-editor decoder selector evidence.
 *
 * <p>Each supported Cubism version is declared as its own {@link ReviewedSliceRecord}; every other
 * artifact fails closed.</p>
 */
public final class EditorSwingHistoryVerificationManifest {

    /** Cubism version reported for the reviewed 5.0.00 artifact. */
    public static final String CUBISM_VERSION_5_0_00 =
            "${record:cubism-5.0.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 =
            "${record:cubism-5.0.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 =
            "${record:cubism-5.0.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 =
            "${record:cubism-5.0.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 =
            "${record:cubism-5.0.04-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 =
            "${record:cubism-5.0.05-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 =
            "${record:cubism-5.0.06-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 =
            "${record:cubism-5.1.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 =
            "${record:cubism-5.1.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 =
            "${record:cubism-5.1.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 =
            "${record:cubism-5.1.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 =
            "${record:cubism-5.2.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 =
            "${record:cubism-5.2.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 =
            "${record:cubism-5.2.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 =
            "${record:cubism-5.2.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 =
            "${record:cubism-5.3.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 =
            "${record:cubism-5.3.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 =
            "${record:cubism-5.3.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 =
            "${record:cubism-5.3.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 =
            "${record:cubism-5.3.04-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 =
            "${record:cubism-5.3.05-editor-swing-history.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_00,
            "${record:cubism-5.0.00-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_00,
            "${record:cubism-5.0.00-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_01,
            "${record:cubism-5.0.01-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_01,
            "${record:cubism-5.0.01-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_02,
            "${record:cubism-5.0.02-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_02,
            "${record:cubism-5.0.02-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_03,
            "${record:cubism-5.0.03-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_03,
            "${record:cubism-5.0.03-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_04,
            "${record:cubism-5.0.04-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_04,
            "${record:cubism-5.0.04-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_05,
            "${record:cubism-5.0.05-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_05,
            "${record:cubism-5.0.05-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_0_06,
            "${record:cubism-5.0.06-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_0_06,
            "${record:cubism-5.0.06-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_00,
            "${record:cubism-5.1.00-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_1_00,
            "${record:cubism-5.1.00-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_01,
            "${record:cubism-5.1.01-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_1_01,
            "${record:cubism-5.1.01-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_02,
            "${record:cubism-5.1.02-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_1_02,
            "${record:cubism-5.1.02-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_1_03,
            "${record:cubism-5.1.03-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_1_03,
            "${record:cubism-5.1.03-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_00,
            "${record:cubism-5.2.00-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_2_00,
            "${record:cubism-5.2.00-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_01,
            "${record:cubism-5.2.01-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_2_01,
            "${record:cubism-5.2.01-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_02,
            "${record:cubism-5.2.02-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_2_02,
            "${record:cubism-5.2.02-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_2_03,
            "${record:cubism-5.2.03-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_2_03,
            "${record:cubism-5.2.03-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_00,
            "${record:cubism-5.3.00-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_3_00,
            "${record:cubism-5.3.00-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_01,
            "${record:cubism-5.3.01-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_3_01,
            "${record:cubism-5.3.01-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_02,
            "${record:cubism-5.3.02-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_3_02,
            "${record:cubism-5.3.02-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_03,
            "${record:cubism-5.3.03-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_3_03,
            "${record:cubism-5.3.03-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_04,
            "${record:cubism-5.3.04-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_3_04,
            "${record:cubism-5.3.04-editor-swing-history.json:profileId}");
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
            ReviewedHostArtifacts.CUBISM_5_3_05,
            "${record:cubism-5.3.05-editor-swing-history.json:verificationId}",
            CUBISM_VERSION_5_3_05,
            "${record:cubism-5.3.05-editor-swing-history.json:profileId}");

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

    /** Adapter slice identity for the editor-swing-history family. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.05-editor-swing-history.json:adapterSliceId}";

    /** Capabilities exposed by all reviewed releases (5.0.00+). */
    public static final Set<String> CAPABILITY_IDS =
            Set.of("cubism.editor-history.swing-ingress", "cubism.editor-history.swing-semantic-read");

    /** Selector aliases every reviewed version (5.0.00+) must authorise in full. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
            "cubism.editor-swing-history.alt-manager.add-edit",
            "cubism.editor-swing-history.alt-manager.can-redo",
            "cubism.editor-swing-history.alt-manager.can-undo",
            "cubism.editor-swing-history.alt-manager.class",
            "cubism.editor-swing-history.alt-manager.discard-all-edits",
            "cubism.editor-swing-history.alt-manager.edits",
            "cubism.editor-swing-history.alt-manager.redo",
            "cubism.editor-swing-history.alt-manager.undo",
            "cubism.editor-swing-history.atlas.add-item-edit.class",
            "cubism.editor-swing-history.atlas.add-item-edit.index",
            "cubism.editor-swing-history.atlas.layer-order-edit.after-index",
            "cubism.editor-swing-history.atlas.layer-order-edit.before-index",
            "cubism.editor-swing-history.atlas.layer-order-edit.class",
            "cubism.editor-swing-history.atlas.remove-item-edit.class",
            "cubism.editor-swing-history.atlas.remove-item-edit.index",
            "cubism.editor-swing-history.atlas.resize-edit.after-height",
            "cubism.editor-swing-history.atlas.resize-edit.after-width",
            "cubism.editor-swing-history.atlas.resize-edit.before-height",
            "cubism.editor-swing-history.atlas.resize-edit.before-width",
            "cubism.editor-swing-history.atlas.resize-edit.class",
            "cubism.editor-swing-history.atlas.tab-edit.after-index",
            "cubism.editor-swing-history.atlas.tab-edit.before-index",
            "cubism.editor-swing-history.atlas.tab-edit.class",
            "cubism.editor-swing-history.base-edit.class",
            "cubism.editor-swing-history.bridge-wrapper.class",
            "cubism.editor-swing-history.bridge-wrapper.wrapped-edit",
            "cubism.editor-swing-history.compound-edit.children",
            "cubism.editor-swing-history.compound-edit.class",
            "cubism.editor-swing-history.compound-edit.count",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.after",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.attr",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.before",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.class",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-e.property",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-in-msec",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-fade-out-msec",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-in-msec",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-fade-out-msec",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.class",
            "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.scene",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.after-index",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.before-index",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.class",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.container",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-m-a.layer-ref",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.added",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.class",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.container",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.index",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-s.layer-ref",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.added",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.class",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.container",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.index",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-u.layer",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.after",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.before",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.class",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-v.target",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.after",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.before",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.class",
            "cubism.editor-swing-history.domain.design-layer.jp-noids-design-layer-b-w.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-0.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.slot-2.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.slot-0.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.slot-2.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.slot-3.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.slot-4.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.slot-5.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-c.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-c.slot-0.delegate",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.slot-0.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.slot-2.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.slot-3.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.slot-4.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-2.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-3.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.slot-4.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.slot-3.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-2.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-4.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-5.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-6.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.slot-7.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-2.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-4.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.slot-5.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.slot-0.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.slot-2.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.slot-0.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.slot-2.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.slot-3.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.slot-4.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.slot-5.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.slot-0.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.slot-2.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.slot-0.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.slot-1.reset-false",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.slot-2.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.slot-0.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.slot-3.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.slot-0.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.slot-3.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.slot-1.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.slot-2.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.slot-3.add-flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.slot-1.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.slot-2.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.slot-3.add-flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.slot-1.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.slot-2.add-flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.slot-1.add-target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.slot-2.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.slot-1.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.slot-2.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.slot-3.add-only-flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.slot-1.add-target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.slot-0.involution",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.slot-1.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.slot-2.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.slot-3.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.slot-0.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.slot-1.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.slot-2.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-0.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-1.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-3.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-4.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-5.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.slot-6.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.slot-1.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.slot-2.after",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.slot-3.before",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.slot-4.opaque",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.class",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-0.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-1.target",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-2.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-3.count",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-4.flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-5.flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-6.add-flag",
            "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.slot-7.count",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.class",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.manager",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-a.texture",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.class",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.manager",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.name",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-b.texture",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.after-index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.before-index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.class",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.manager",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-editor-a-c.texture",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.class",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.draw-layer",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-layer",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-a.source-region",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-b.after-index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-b.before-index",
            "cubism.editor-swing-history.domain.morph-editor.jp-live2d-cubism-ui-morph-texture-relocator3-impl-a-b.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.added",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.effect",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.index",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-effect-c.track",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-first",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-second",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.after-third",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-first",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-second",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.before-third",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-f-c-a.scene",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.added",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.group",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.index",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-b.track",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.after",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.before",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-cap-c.track",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.after-index",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.before-index",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.group",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-p-a.track",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.after",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.before",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.class",
            "cubism.editor-swing-history.domain.movie-editor.jp-noids-movie-ui-g-v-a.track",
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.after",
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.before",
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.class",
            "cubism.editor-swing-history.domain.swing-core.jp-noids-ui-l-e.target",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.after",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.before",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.class",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.column",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-c.row",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.class",
            "cubism.editor-swing-history.domain.swing-ui.com-live2d-ui-swing-impl-cap-e-e.edits",
            "cubism.editor-swing-history.manager-interface.can-redo",
            "cubism.editor-swing-history.manager-interface.can-undo",
            "cubism.editor-swing-history.manager-interface.class",
            "cubism.editor-swing-history.manager-interface.edits",
            "cubism.editor-swing-history.manager.add-edit",
            "cubism.editor-swing-history.manager.can-redo",
            "cubism.editor-swing-history.manager.can-undo",
            "cubism.editor-swing-history.manager.class",
            "cubism.editor-swing-history.manager.discard-all-edits",
            "cubism.editor-swing-history.manager.edits",
            "cubism.editor-swing-history.manager.end-group",
            "cubism.editor-swing-history.manager.group-active",
            "cubism.editor-swing-history.manager.recording-enabled",
            "cubism.editor-swing-history.manager.redo",
            "cubism.editor-swing-history.manager.undo",
            "cubism.editor-swing-history.manager.undo-or-redo",
            "cubism.editor-swing-history.movie-track.attr-edit.after",
            "cubism.editor-swing-history.movie-track.attr-edit.before",
            "cubism.editor-swing-history.movie-track.attr-edit.class",
            "cubism.editor-swing-history.movie-track.attr-edit.target",
            "cubism.editor-swing-history.movie-track.attr.id",
            "cubism.editor-swing-history.movie-track.attr.name",
            "cubism.editor-swing-history.movie-track.bounds-edit.after-duration",
            "cubism.editor-swing-history.movie-track.bounds-edit.after-offset",
            "cubism.editor-swing-history.movie-track.bounds-edit.after-start",
            "cubism.editor-swing-history.movie-track.bounds-edit.before-duration",
            "cubism.editor-swing-history.movie-track.bounds-edit.before-offset",
            "cubism.editor-swing-history.movie-track.bounds-edit.before-start",
            "cubism.editor-swing-history.movie-track.bounds-edit.class",
            "cubism.editor-swing-history.movie-track.bounds-edit.track",
            "cubism.editor-swing-history.movie-track.duration-edit.after",
            "cubism.editor-swing-history.movie-track.duration-edit.before",
            "cubism.editor-swing-history.movie-track.duration-edit.class",
            "cubism.editor-swing-history.movie-track.duration-edit.track",
            "cubism.editor-swing-history.movie-track.marker-edit.after",
            "cubism.editor-swing-history.movie-track.marker-edit.before",
            "cubism.editor-swing-history.movie-track.marker-edit.class",
            "cubism.editor-swing-history.movie-track.marker-edit.track",
            "cubism.editor-swing-history.movie-track.membership-edit.added",
            "cubism.editor-swing-history.movie-track.membership-edit.class",
            "cubism.editor-swing-history.movie-track.membership-edit.index",
            "cubism.editor-swing-history.movie-track.membership-edit.track",
            "cubism.editor-swing-history.movie-track.rename-edit.after",
            "cubism.editor-swing-history.movie-track.rename-edit.before",
            "cubism.editor-swing-history.movie-track.rename-edit.class",
            "cubism.editor-swing-history.movie-track.rename-edit.track",
            "cubism.editor-swing-history.movie-track.start-edit.after",
            "cubism.editor-swing-history.movie-track.start-edit.before",
            "cubism.editor-swing-history.movie-track.start-edit.class",
            "cubism.editor-swing-history.movie-track.start-edit.track",
            "cubism.editor-swing-history.movie-track.track.id",
            "cubism.editor-swing-history.movie-track.track.name",
            "cubism.editor-swing-history.physics.preset-edit.after",
            "cubism.editor-swing-history.physics.preset-edit.before",
            "cubism.editor-swing-history.physics.preset-edit.class",
            "cubism.editor-swing-history.physics.preset-edit.target",
            "cubism.editor-swing-history.physics.preset.input-group",
            "cubism.editor-swing-history.physics.preset.model-group",
            "cubism.editor-swing-history.physics.preset.output-group",
            "cubism.editor-swing-history.physics.setting-edit.after",
            "cubism.editor-swing-history.physics.setting-edit.before",
            "cubism.editor-swing-history.physics.setting-edit.class",
            "cubism.editor-swing-history.physics.setting-edit.guid",
            "cubism.editor-swing-history.physics.setting-edit.source-set",
            "cubism.editor-swing-history.physics.setting.name",
            "cubism.editor-swing-history.physics.settings-set-edit.after",
            "cubism.editor-swing-history.physics.settings-set-edit.before",
            "cubism.editor-swing-history.physics.settings-set-edit.class",
            "cubism.editor-swing-history.physics.settings-set-edit.target",
            "cubism.editor-swing-history.physics.settings-set.fps",
            "cubism.editor-swing-history.physics.settings-set.sources",
            "cubism.editor-swing-history.random-pose.group-data.is-expand",
            "cubism.editor-swing-history.random-pose.group-data.set-expand",
            "cubism.editor-swing-history.random-pose.manager.current",
            "cubism.editor-swing-history.random-pose.manager.current-index",
            "cubism.editor-swing-history.random-pose.manager.set-current-index",
            "cubism.editor-swing-history.random-pose.manager.settings",
            "cubism.editor-swing-history.random-pose.manager.verify",
            "cubism.editor-swing-history.random-pose.model-source.get-setting",
            "cubism.editor-swing-history.random-pose.param-data.is-enable",
            "cubism.editor-swing-history.random-pose.param-data.set-enable",
            "cubism.editor-swing-history.random-pose.setting.do-execute",
            "cubism.editor-swing-history.random-pose.setting.groups",
            "cubism.editor-swing-history.random-pose.setting.parameters",
            "cubism.editor-swing-history.random-pose.setting.scroll-position",
            "cubism.editor-swing-history.random-pose.setting.set-scroll-position",
            "cubism.editor-swing-history.random-pose.setting.verify",
            "cubism.editor-swing-history.scene-blending.copy-context.init",
            "cubism.editor-swing-history.scene-blending.guid.uuid-string",
            "cubism.editor-swing-history.scene-blending.playlist-data.deep-copy",
            "cubism.editor-swing-history.scene-blending.playlist-data.guid",
            "cubism.editor-swing-history.scene-blending.playlist-data.list",
            "cubism.editor-swing-history.scene-blending.playlist-data.name",
            "cubism.editor-swing-history.scene-blending.playlist-data.set-guid",
            "cubism.editor-swing-history.scene-blending.playlist-data.set-list",
            "cubism.editor-swing-history.scene-blending.playlist-data.set-name",
            "cubism.editor-swing-history.scene-blending.playlist-guid.init",
            "cubism.editor-swing-history.scene-blending.playlist-item-data.deep-copy",
            "cubism.editor-swing-history.scene-blending.playlist-item-data.guid",
            "cubism.editor-swing-history.scene-blending.playlist-item-data.set-guid",
            "cubism.editor-swing-history.scene-blending.scene-group-data.deep-copy",
            "cubism.editor-swing-history.scene-blending.scene-group-data.guid",
            "cubism.editor-swing-history.scene-blending.scene-group-data.list",
            "cubism.editor-swing-history.scene-blending.scene-group-data.name",
            "cubism.editor-swing-history.scene-blending.scene-group-data.set-guid",
            "cubism.editor-swing-history.scene-blending.scene-group-data.set-list",
            "cubism.editor-swing-history.scene-blending.scene-group-data.set-name",
            "cubism.editor-swing-history.scene-blending.scene-group-guid.init",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.deep-copy",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.scene-guid",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.set-scene-guid",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.set-type",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.set-weight",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.type",
            "cubism.editor-swing-history.scene-blending.scene-group-item-data.weight",
            "cubism.editor-swing-history.scene-blending.scene-group-item-type.additive",
            "cubism.editor-swing-history.scene-blending.scene-group-item-type.overwrite",
            "cubism.editor-swing-history.scene-blending.scene-guid.init",
            "cubism.editor-swing-history.scene-blending.settings-edit.after",
            "cubism.editor-swing-history.scene-blending.settings-edit.before",
            "cubism.editor-swing-history.scene-blending.settings-edit.class",
            "cubism.editor-swing-history.scene-blending.settings-edit.target",
            "cubism.editor-swing-history.scene-blending.source.deep-copy",
            "cubism.editor-swing-history.scene-blending.source.guid",
            "cubism.editor-swing-history.scene-blending.source.playlists",
            "cubism.editor-swing-history.scene-blending.source.reinit",
            "cubism.editor-swing-history.scene-blending.source.scene-groups",
            "cubism.editor-swing-history.scene-blending.source.selected-playlist",
            "cubism.editor-swing-history.scene-blending.source.selected-scene-group",
            "cubism.editor-swing-history.scene-blending.source.set-selected-playlist",
            "cubism.editor-swing-history.scene-blending.source.set-selected-scene-group",
            "cubism.editor-swing-history.summary.affine-transform.create-inverse",
            "cubism.editor-swing-history.summary.base-creator-ent.base-data-creator",
            "cubism.editor-swing-history.summary.base-creator-ent.base-data-id",
            "cubism.editor-swing-history.summary.base-creator-ent.opacity",
            "cubism.editor-swing-history.summary.base-data-creator.local-name",
            "cubism.editor-swing-history.summary.draw-data-creator.local-name",
            "cubism.editor-swing-history.summary.id.value",
            "cubism.editor-swing-history.summary.layer-ref.editable",
            "cubism.editor-swing-history.summary.layer-ref.opacity",
            "cubism.editor-swing-history.summary.layer-ref.transform",
            "cubism.editor-swing-history.summary.layer-ref.visible",
            "cubism.editor-swing-history.summary.ld-color.alpha",
            "cubism.editor-swing-history.summary.ld-color.blue",
            "cubism.editor-swing-history.summary.ld-color.green",
            "cubism.editor-swing-history.summary.ld-color.red",
            "cubism.editor-swing-history.summary.ld-image.height",
            "cubism.editor-swing-history.summary.ld-image.width",
            "cubism.editor-swing-history.summary.model.name",
            "cubism.editor-swing-history.summary.paint-xs.get-paint",
            "cubism.editor-swing-history.summary.param-def-set.param-def-list",
            "cubism.editor-swing-history.summary.parts-data.local-name",
            "cubism.editor-swing-history.summary.parts-data.short-name",
            "cubism.editor-swing-history.summary.parts-object.data-id",
            "cubism.editor-swing-history.summary.point-shape-fill-point.parent",
            "cubism.editor-swing-history.summary.point-shape-fill-point.weight",
            "cubism.editor-swing-history.summary.point-shape-fill.stroke-opacity",
            "cubism.editor-swing-history.summary.point-shape-fill.to-string",
            "cubism.editor-swing-history.summary.relocator-draw-layer.ddc",
            "cubism.editor-swing-history.summary.relocator-source-layer.source-region",
            "cubism.editor-swing-history.summary.relocator-source-layer.src-tex-image",
            "cubism.editor-swing-history.summary.source-image.combo-box-text",
            "cubism.editor-swing-history.summary.source-region-psd-layer.layer-image",
            "cubism.editor-swing-history.summary.source-region-psd-layer.source-image",
            "cubism.editor-swing-history.summary.source-region-psd-layer.to-string",
            "cubism.editor-swing-history.summary.source-region.region-image",
            "cubism.editor-swing-history.summary.source-region.source-image",
            "cubism.editor-swing-history.summary.texture-image.height",
            "cubism.editor-swing-history.summary.texture-image.name",
            "cubism.editor-swing-history.summary.texture-image.width",
            "cubism.editor-swing-history.summary.texture-manager.count",
            "cubism.editor-swing-history.table-cell-editor.class",
            "cubism.editor-swing-history.table-cell-editor.stop-cell-editing",
            "cubism.editor-swing-history.table-checkbox-editor.class",
            "cubism.editor-swing-history.table-checkbox-editor.commit-edit",
            "cubism.editor-swing-history.table.class",
            "cubism.editor-swing-history.table.process-key-event",
            "cubism.editor-swing-history.table.undo-manager",
            "cubism.editor-swing-history.template.affine.m00",
            "cubism.editor-swing-history.template.affine.m01",
            "cubism.editor-swing-history.template.affine.m02",
            "cubism.editor-swing-history.template.affine.m10",
            "cubism.editor-swing-history.template.affine.m11",
            "cubism.editor-swing-history.template.affine.m12",
            "cubism.editor-swing-history.template.transform-edit.after",
            "cubism.editor-swing-history.template.transform-edit.before",
            "cubism.editor-swing-history.template.transform-edit.class",
            "cubism.editor-swing-history.template.transform-edit.target",
            "cubism.editor-swing-history.movie-editor.scene.movie-info",
            "cubism.editor-swing-history.movie-editor.movie-info.duration",
            "cubism.editor-swing-history.movie-editor.movie-info.workspace-start",
            "cubism.editor-swing-history.movie-editor.movie-info.workspace-end",
            "cubism.editor-swing-history.movie-editor.track.visual-handler",
            "cubism.editor-swing-history.movie-editor.visual-handler.snapshot",
            "cubism.editor-swing-history.movie-editor.text-track.text-layer",
            "cubism.editor-swing-history.movie-track.track.start",
            "cubism.editor-swing-history.movie-track.track.duration",
            "cubism.editor-swing-history.movie-track.track.internal-offset",
            "cubism.editor-swing-history.movie-track.track.visible",
            "cubism.editor-swing-history.movie-track.track.editable",
            "cubism.editor-swing-history.movie-track.state-snapshot.visible",
            "cubism.editor-swing-history.movie-track.state-snapshot.editable",
            "cubism.editor-swing-history.physics.settings-source-set.get-by-guid",
            "cubism.editor-swing-history.swing-ui.cell-edit.table",
            "cubism.editor-swing-history.design-layer.layer.layer-ref",
            "cubism.editor-swing-history.legacy-ui.app.registry",
            "cubism.editor-swing-history.legacy-ui.registry.lookup",
            "cubism.editor-swing-history.legacy-ui.color-param.get-color",
            "cubism.editor-swing-history.legacy-ui.point-shape-fill.get-paint",
            "cubism.editor-swing-history.legacy-ui.texture-editor.controller",
            "cubism.editor-swing-history.legacy-ui.texture-controller.manager",
            "cubism.editor-swing-history.legacy-ui.texture-manager.pages",
            "cubism.editor-swing-history.legacy-ui.texture-page.image",
            "cubism.editor-swing-history.legacy-ui.ld-image.buffered-image");

    /** Selector alias for {@code CRandomPoseSetting.isExecute(CParameterId)} on Cubism 5.0.06+. */
    public static final Set<String> RANDOM_POSE_IS_EXECUTE_ALIASES =
            Set.of("cubism.editor-swing-history.random-pose.setting.is-execute");

    /** Selector aliases for parameter-dialog table batch-edit handlers on Cubism 5.3.00+. */
    public static final Set<String> TABLE_PARAM_DIALOG_BATCH_ALIASES = Set.of(
            "cubism.editor-swing-history.table-param-dialog-batch-check.class",
            "cubism.editor-swing-history.table-param-dialog-batch-check.invoke",
            "cubism.editor-swing-history.table-param-dialog-batch-uncheck.class",
            "cubism.editor-swing-history.table-param-dialog-batch-uncheck.invoke");

    private static final Set<ReviewedSliceRecord> RECORDS_PRE_5_0_06 =
            Set.of(RECORD_5_0_00, RECORD_5_0_01, RECORD_5_0_02, RECORD_5_0_03, RECORD_5_0_04, RECORD_5_0_05);

    private static final Set<ReviewedSliceRecord> RECORDS_PRE_5_3_00 = Set.of(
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
            RECORD_5_2_03);

    /**
     * Reviewed exact Cubism versions this editor-swing-history trust root can serve.
     *
     * @return the reviewed Cubism Editor versions covered by this manifest
     */
    public static Set<String> reviewedCubismVersions() {
        return ReviewedVersions.since("5.0.00");
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record =
                ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "editor-swing-history");
        final java.util.LinkedHashSet<String> aliases = new java.util.LinkedHashSet<>(REQUIRED_ALIASES);
        if (!RECORDS_PRE_5_0_06.contains(record)) {
            aliases.addAll(RANDOM_POSE_IS_EXECUTE_ALIASES);
        }
        if (!RECORDS_PRE_5_3_00.contains(record)) {
            aliases.addAll(TABLE_PARAM_DIALOG_BATCH_ALIASES);
        }
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, Set.copyOf(aliases));
    }

    private EditorSwingHistoryVerificationManifest() {}
}
