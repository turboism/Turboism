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
    public static final String CUBISM_VERSION_5_0_00 = "${record:cubism-5.0.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.01 artifact. */
    public static final String CUBISM_VERSION_5_0_01 = "${record:cubism-5.0.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.02 artifact. */
    public static final String CUBISM_VERSION_5_0_02 = "${record:cubism-5.0.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.03 artifact. */
    public static final String CUBISM_VERSION_5_0_03 = "${record:cubism-5.0.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.04 artifact. */
    public static final String CUBISM_VERSION_5_0_04 = "${record:cubism-5.0.04-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.05 artifact. */
    public static final String CUBISM_VERSION_5_0_05 = "${record:cubism-5.0.05-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.0.06 artifact. */
    public static final String CUBISM_VERSION_5_0_06 = "${record:cubism-5.0.06-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.00 artifact. */
    public static final String CUBISM_VERSION_5_1_00 = "${record:cubism-5.1.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.01 artifact. */
    public static final String CUBISM_VERSION_5_1_01 = "${record:cubism-5.1.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.02 artifact. */
    public static final String CUBISM_VERSION_5_1_02 = "${record:cubism-5.1.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.1.03 artifact. */
    public static final String CUBISM_VERSION_5_1_03 = "${record:cubism-5.1.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.00 artifact. */
    public static final String CUBISM_VERSION_5_2_00 = "${record:cubism-5.2.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.01 artifact. */
    public static final String CUBISM_VERSION_5_2_01 = "${record:cubism-5.2.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.02 artifact. */
    public static final String CUBISM_VERSION_5_2_02 = "${record:cubism-5.2.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.2.03 artifact. */
    public static final String CUBISM_VERSION_5_2_03 = "${record:cubism-5.2.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.00 artifact. */
    public static final String CUBISM_VERSION_5_3_00 = "${record:cubism-5.3.00-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.01 artifact. */
    public static final String CUBISM_VERSION_5_3_01 = "${record:cubism-5.3.01-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.02 artifact. */
    public static final String CUBISM_VERSION_5_3_02 = "${record:cubism-5.3.02-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.03 artifact. */
    public static final String CUBISM_VERSION_5_3_03 = "${record:cubism-5.3.03-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.04 artifact. */
    public static final String CUBISM_VERSION_5_3_04 = "${record:cubism-5.3.04-editor-swing-history.json:cubismVersion}";
    /** Cubism version reported for the reviewed 5.3.05 artifact. */
    public static final String CUBISM_VERSION_5_3_05 = "${record:cubism-5.3.05-editor-swing-history.json:cubismVersion}";

    /** Reviewed record admitted for exact Cubism 5.0.00. */
    public static final ReviewedSliceRecord RECORD_5_0_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_00,
        "${record:cubism-5.0.00-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_00,
        "${record:cubism-5.0.00-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.01. */
    public static final ReviewedSliceRecord RECORD_5_0_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_01,
        "${record:cubism-5.0.01-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_01,
        "${record:cubism-5.0.01-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.02. */
    public static final ReviewedSliceRecord RECORD_5_0_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_02,
        "${record:cubism-5.0.02-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_02,
        "${record:cubism-5.0.02-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.03. */
    public static final ReviewedSliceRecord RECORD_5_0_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_03,
        "${record:cubism-5.0.03-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_03,
        "${record:cubism-5.0.03-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.04. */
    public static final ReviewedSliceRecord RECORD_5_0_04 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_04,
        "${record:cubism-5.0.04-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_04,
        "${record:cubism-5.0.04-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.05. */
    public static final ReviewedSliceRecord RECORD_5_0_05 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_05,
        "${record:cubism-5.0.05-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_05,
        "${record:cubism-5.0.05-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.0.06. */
    public static final ReviewedSliceRecord RECORD_5_0_06 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_0_06,
        "${record:cubism-5.0.06-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_0_06,
        "${record:cubism-5.0.06-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.00. */
    public static final ReviewedSliceRecord RECORD_5_1_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_00,
        "${record:cubism-5.1.00-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_1_00,
        "${record:cubism-5.1.00-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.01. */
    public static final ReviewedSliceRecord RECORD_5_1_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_01,
        "${record:cubism-5.1.01-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_1_01,
        "${record:cubism-5.1.01-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.02. */
    public static final ReviewedSliceRecord RECORD_5_1_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_02,
        "${record:cubism-5.1.02-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_1_02,
        "${record:cubism-5.1.02-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.1.03. */
    public static final ReviewedSliceRecord RECORD_5_1_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_1_03,
        "${record:cubism-5.1.03-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_1_03,
        "${record:cubism-5.1.03-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.00. */
    public static final ReviewedSliceRecord RECORD_5_2_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_00,
        "${record:cubism-5.2.00-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_2_00,
        "${record:cubism-5.2.00-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.01. */
    public static final ReviewedSliceRecord RECORD_5_2_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_01,
        "${record:cubism-5.2.01-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_2_01,
        "${record:cubism-5.2.01-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.02. */
    public static final ReviewedSliceRecord RECORD_5_2_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_02,
        "${record:cubism-5.2.02-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_2_02,
        "${record:cubism-5.2.02-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.2.03. */
    public static final ReviewedSliceRecord RECORD_5_2_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_2_03,
        "${record:cubism-5.2.03-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_2_03,
        "${record:cubism-5.2.03-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.00. */
    public static final ReviewedSliceRecord RECORD_5_3_00 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_00,
        "${record:cubism-5.3.00-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_3_00,
        "${record:cubism-5.3.00-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.01. */
    public static final ReviewedSliceRecord RECORD_5_3_01 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_01,
        "${record:cubism-5.3.01-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_3_01,
        "${record:cubism-5.3.01-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.02. */
    public static final ReviewedSliceRecord RECORD_5_3_02 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_02,
        "${record:cubism-5.3.02-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_3_02,
        "${record:cubism-5.3.02-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.03. */
    public static final ReviewedSliceRecord RECORD_5_3_03 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_03,
        "${record:cubism-5.3.03-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_3_03,
        "${record:cubism-5.3.03-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.04. */
    public static final ReviewedSliceRecord RECORD_5_3_04 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_04,
        "${record:cubism-5.3.04-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_3_04,
        "${record:cubism-5.3.04-editor-swing-history.json:profileId}"
    );
    /** Reviewed record admitted for exact Cubism 5.3.05. */
    public static final ReviewedSliceRecord RECORD_5_3_05 = new ReviewedSliceRecord(
        ReviewedHostArtifacts.CUBISM_5_3_05,
        "${record:cubism-5.3.05-editor-swing-history.json:verificationId}",
        CUBISM_VERSION_5_3_05,
        "${record:cubism-5.3.05-editor-swing-history.json:profileId}"
    );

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
        RECORD_5_3_05
    );

    /** Adapter slice identity for the editor-swing-history family. */
    public static final String ADAPTER_SLICE_ID = "${record:cubism-5.3.05-editor-swing-history.json:adapterSliceId}";

    /** Capabilities exposed by all reviewed releases (5.0.00+). */
    public static final Set<String> CAPABILITY_IDS = Set.of(
        "cubism.editor-history.swing-ingress",
        "cubism.editor-history.swing-semantic-read"
    );

    /** Selector aliases every reviewed version (5.0.00+) must authorise in full. */
    public static final Set<String> REQUIRED_ALIASES = Set.of(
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
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-end",
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.after-start",
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-end",
        "cubism.editor-swing-history.domain.anime.jp-live2d-anime-ctrl-a-f.before-start",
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
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-a-u-c.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-a.field-5",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-b.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-c.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-c.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-a.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-b.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-c.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-d.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-e.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-f.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-g.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-h.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-i.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-j.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-cap-k.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-d.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-5",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-6",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-e.field-7",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-f.field-5",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-g.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-h.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-i.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-j.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-k.field-5",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-l.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-m.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-n.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-o.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-q.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-s.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-t.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-u.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-v.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-w.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-x.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-y.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-f-z.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-a-g-g.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-cap-b-m.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-5",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-ui-u-c-d.field-6",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-ah-a.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.class",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-0",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-1",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-2",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-3",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-4",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-5",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-6",
        "cubism.editor-swing-history.domain.legacy-ui.jp-live2d-cubism-view-event-aj-a.field-7",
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
        "cubism.editor-swing-history.manager.add-edit",
        "cubism.editor-swing-history.manager.can-redo",
        "cubism.editor-swing-history.manager.can-undo",
        "cubism.editor-swing-history.manager.class",
        "cubism.editor-swing-history.manager.discard-all-edits",
        "cubism.editor-swing-history.manager.edits",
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
        "cubism.editor-swing-history.scene-blending.settings-edit.after",
        "cubism.editor-swing-history.scene-blending.settings-edit.before",
        "cubism.editor-swing-history.scene-blending.settings-edit.class",
        "cubism.editor-swing-history.scene-blending.settings-edit.target",
        "cubism.editor-swing-history.scene-blending.source.guid",
        "cubism.editor-swing-history.scene-blending.source.playlists",
        "cubism.editor-swing-history.scene-blending.source.scene-groups",
        "cubism.editor-swing-history.template.affine.m00",
        "cubism.editor-swing-history.template.affine.m01",
        "cubism.editor-swing-history.template.affine.m02",
        "cubism.editor-swing-history.template.affine.m10",
        "cubism.editor-swing-history.template.affine.m11",
        "cubism.editor-swing-history.template.affine.m12",
        "cubism.editor-swing-history.template.transform-edit.after",
        "cubism.editor-swing-history.template.transform-edit.before",
        "cubism.editor-swing-history.template.transform-edit.class",
        "cubism.editor-swing-history.template.transform-edit.target"
    );

    /**
     * Reviewed exact Cubism versions this editor-swing-history trust root can serve.
     *
     * @return the reviewed Cubism Editor versions covered by this manifest
     */
    public static Set<String> reviewedCubismVersions() {
        return ReviewedVersions.since("5.0.00");
    }

    static PinnedVerifiedResolverWorkflow.Manifest forArtifact(final HostArtifactDigest artifact) {
        final ReviewedSliceRecord record = ReviewedSliceRecord.requireReviewed(RECORDS, artifact, "editor-swing-history");
        return record.toManifest(ADAPTER_SLICE_ID, CAPABILITY_IDS, REQUIRED_ALIASES);
    }

    private EditorSwingHistoryVerificationManifest() {
    }
}
