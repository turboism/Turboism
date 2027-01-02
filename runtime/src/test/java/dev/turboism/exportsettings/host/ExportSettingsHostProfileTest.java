package dev.turboism.exportsettings.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.contract.StaticSelector;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Pins the reviewed export-settings selector tuples for 5.2.03, 5.3.02 and 5.3.03.
 *
 * <p>These literals are the only thing standing between the transformer and an unreviewed host, so
 * they are asserted directly rather than derived. A deliberate host re-review must update this test
 * in the same change as the profile.</p>
 */
class ExportSettingsHostProfileTest {

    private static final String DIALOG_OWNER = "com/live2d/cubism/doc/model/exporter/e";
    private static final String WINDOW_BASE = "com/live2d/ui/window/y";

    @Test
    void exact5302SelectorsMatchTheReviewedDialogShape() {
        final ExportSettingsHostProfile profile = ExportSettingsHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_02)
                .orElseThrow();
        assertEquals("5.3.02", profile.hostVersion());

        assertEquals(StaticSelector.Kind.CLASS, profile.dialogOwner().kind());
        assertEquals(DIALOG_OWNER, profile.dialogOwner().ownerInternalName());
        assertEquals(StaticSelector.ACCESS_PUBLIC, profile.dialogOwner().requiredAccessFlags());

        assertEquals(
                StaticSelector.Kind.CONSTRUCTOR, profile.dialogConstructor().kind());
        assertEquals(DIALOG_OWNER, profile.dialogConstructor().ownerInternalName());
        assertEquals("<init>", profile.dialogConstructor().memberName());
        assertEquals(
                "(Lcom/live2d/cubism/doc/model/CModelSource;)V",
                profile.dialogConstructor().descriptor());
        assertEquals(StaticSelector.ACCESS_PUBLIC, profile.dialogConstructor().requiredAccessFlags());

        assertEquals("a", profile.dialogShow().memberName());
        assertEquals(
                "(Lcom/live2d/ui/window/V;Lcom/live2d/cubism/doc/model/exporter/"
                        + "CModelExportSettingDialogData;Lcom/live2d/cubism/doc/model/exporter/"
                        + "CModelExportSettingDialogData;)Z",
                profile.dialogShow().descriptor());
        assertEquals(StaticSelector.ACCESS_PUBLIC, profile.dialogShow().requiredAccessFlags());

        assertEquals("b", profile.dialogContentBuilder().memberName());
        assertEquals("()V", profile.dialogContentBuilder().descriptor());
        assertEquals(0, profile.dialogContentBuilder().requiredAccessFlags());

        assertEquals(StaticSelector.Kind.FIELD, profile.dialogWindowField().kind());
        assertEquals("c", profile.dialogWindowField().memberName());
        assertEquals("L" + WINDOW_BASE + ";", profile.dialogWindowField().descriptor());
        assertEquals(0, profile.dialogWindowField().requiredAccessFlags());

        assertEquals(StaticSelector.Kind.CLASS, profile.windowClass().kind());
        assertEquals(WINDOW_BASE, profile.windowClass().ownerInternalName());

        assertEquals("e", profile.windowJDialog().memberName());
        assertEquals("()Ljavax/swing/JDialog;", profile.windowJDialog().descriptor());
        assertEquals(StaticSelector.ACCESS_PUBLIC, profile.windowJDialog().requiredAccessFlags());
    }

    @Test
    void everyMemberSelectorForbidsStaticBinding() {
        final ExportSettingsHostProfile profile = ExportSettingsHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_02)
                .orElseThrow();
        for (StaticSelector selector : profile.selectors()) {
            if (selector.kind() == StaticSelector.Kind.CLASS) {
                assertEquals(0, selector.forbiddenAccessFlags(), selector.alias());
                continue;
            }
            assertNotEquals(
                    0,
                    selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC,
                    "instance member must reject a static binding: " + selector.alias());
        }
    }

    @Test
    void eachSelectorCarriesADistinctReviewedMappingIdentity() {
        final List<String> aliases =
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_02)
                        .orElseThrow()
                        .selectors()
                        .stream()
                        .map(StaticSelector::alias)
                        .toList();
        assertEquals(7, aliases.size());
        assertEquals(7, aliases.stream().distinct().count());
        assertTrue(aliases.containsAll(List.of(
                ExportSettingsHostProfile.DIALOG_OWNER_ALIAS,
                ExportSettingsHostProfile.DIALOG_CONSTRUCTOR_ALIAS,
                ExportSettingsHostProfile.DIALOG_SHOW_ALIAS,
                ExportSettingsHostProfile.DIALOG_CONTENT_BUILDER_ALIAS,
                ExportSettingsHostProfile.DIALOG_WINDOW_FIELD_ALIAS,
                ExportSettingsHostProfile.WINDOW_CLASS_ALIAS,
                ExportSettingsHostProfile.WINDOW_JDIALOG_ALIAS)));
    }

    @Test
    void exact5203SelectorsMatchTheReviewedDialogShape() {
        final ExportSettingsHostProfile profile = ExportSettingsHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_2_03)
                .orElseThrow();
        assertEquals("5.2.03", profile.hostVersion());
        assertEquals(DIALOG_OWNER, profile.dialogOwner().ownerInternalName());
        // The 5.2.03 abstract window panel is X, not the 5.3.x V.
        assertEquals(
                "(Lcom/live2d/ui/window/X;Lcom/live2d/cubism/doc/model/exporter/"
                        + "CModelExportSettingDialogData;Lcom/live2d/cubism/doc/model/exporter/"
                        + "CModelExportSettingDialogData;)Z",
                profile.dialogShow().descriptor());
        assertEquals("L" + WINDOW_BASE + ";", profile.dialogWindowField().descriptor());
        assertEquals(WINDOW_BASE, profile.windowClass().ownerInternalName());
        assertEquals("()Ljavax/swing/JDialog;", profile.windowJDialog().descriptor());
    }

    @Test
    void exact5303SelectorsMatchTheReviewedDialogShape() {
        final ExportSettingsHostProfile profile = ExportSettingsHostProfile.forArtifact(
                        ReviewedHostArtifacts.CUBISM_5_3_03)
                .orElseThrow();
        assertEquals("5.3.03", profile.hostVersion());
        assertEquals(
                "(Lcom/live2d/ui/window/V;Lcom/live2d/cubism/doc/model/exporter/"
                        + "CModelExportSettingDialogData;Lcom/live2d/cubism/doc/model/exporter/"
                        + "CModelExportSettingDialogData;)Z",
                profile.dialogShow().descriptor());
        assertEquals("L" + WINDOW_BASE + ";", profile.dialogWindowField().descriptor());
    }

    @Test
    void exact5000To5002SelectorsUseWindowBaseZ() {
        for (final String version : List.of("5.0.00", "5.0.01", "5.0.02")) {
            final ExportSettingsHostProfile profile =
                    ExportSettingsHostProfile.forReviewedVersion(version).orElseThrow();
            assertEquals("com/live2d/ui/window/z", profile.windowClass().ownerInternalName(), version);
            assertEquals("Lcom/live2d/ui/window/z;", profile.dialogWindowField().descriptor(), version);
            assertEquals("com/live2d/ui/window/z", profile.windowJDialog().ownerInternalName(), version);
        }
        final ExportSettingsHostProfile v5003 =
                ExportSettingsHostProfile.forReviewedVersion("5.0.03").orElseThrow();
        assertEquals(WINDOW_BASE, v5003.windowClass().ownerInternalName());
        assertEquals("L" + WINDOW_BASE + ";", v5003.dialogWindowField().descriptor());
    }

    @Test
    void everyProfileMemberSelectorForbidsStaticBinding() {
        for (ExportSettingsHostProfile profile : List.of(
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_2_03)
                        .orElseThrow(),
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_02)
                        .orElseThrow(),
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_03)
                        .orElseThrow())) {
            for (StaticSelector selector : profile.selectors()) {
                if (selector.kind() == StaticSelector.Kind.CLASS) {
                    assertEquals(0, selector.forbiddenAccessFlags(), selector.alias());
                    continue;
                }
                assertNotEquals(
                        0,
                        selector.forbiddenAccessFlags() & StaticSelector.ACCESS_STATIC,
                        "instance member must reject a static binding: " + selector.alias());
            }
        }
    }

    @Test
    void eachProfileCarriesItsOwnReviewedMappingIdentities() {
        final List<String> mappingIds = new java.util.ArrayList<>();
        for (ExportSettingsHostProfile profile : List.of(
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_2_03)
                        .orElseThrow(),
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_02)
                        .orElseThrow(),
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_03)
                        .orElseThrow())) {
            profile.selectors().forEach(selector -> mappingIds.add(selector.mappingId()));
        }
        assertEquals(21, mappingIds.size());
        assertEquals(21, mappingIds.stream().distinct().count());
    }

    @Test
    void onlyTheExactReviewedArtifactsResolveAProfile() {
        assertEquals(
                "5.2.03",
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_2_03)
                        .orElseThrow()
                        .hostVersion());
        assertEquals(
                "5.3.02",
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_02)
                        .orElseThrow()
                        .hostVersion());
        assertEquals(
                "5.3.03",
                ExportSettingsHostProfile.forArtifact(ReviewedHostArtifacts.CUBISM_5_3_03)
                        .orElseThrow()
                        .hostVersion());
        assertTrue(ExportSettingsHostProfile.forArtifact(
                        new dev.turboism.mapping.verification.contract.HostArtifactDigest(1L, "0".repeat(64)))
                .isEmpty());
        assertEquals(
                List.of(
                        "5.0.00", "5.0.01", "5.0.02", "5.0.03", "5.0.04", "5.0.05", "5.0.06", "5.1.00", "5.1.01",
                        "5.1.02", "5.1.03", "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02",
                        "5.3.03", "5.3.04", "5.3.05"),
                ExportSettingsHostProfile.supportedHostVersions());
    }

    /**
     * Pins the reviewed window panel of every release and keeps both export tables aligned.
     *
     * <p>javap on every reviewed jar puts the dialog parameter at {@code window/Y} on
     * 5.0.00–5.0.02, {@code window/X} on 5.0.03–5.2.03 and {@code window/V} from 5.3.00 on.
     * The export-settings and protected-export tables state the same panel, so an edit that
     * breaks one of them fails here.</p>
     */
    @Test
    void everyReviewedReleaseResolvesItsReviewedWindowPanel() {
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final String expected = expectedWindowPanel(version);
            assertEquals(expected, TargetClassTable.value("export-settings", version, "windowPanel"), version);
            assertEquals(expected, TargetClassTable.value("protected-export", version, "windowPanel"), version);
            final String expectedWindowBase =
                    version.compareTo("5.0.03") < 0 ? "com/live2d/ui/window/z" : "com/live2d/ui/window/y";
            assertEquals(
                    List.of("com/live2d/cubism/doc/model/exporter/e", expected, expectedWindowBase),
                    TargetClassTable.classes("export-settings", version),
                    version);
            assertEquals(
                    List.of("com/live2d/cubism/doc/model/exporter/b", expected),
                    TargetClassTable.classes("protected-export", version),
                    version);

            final var resolved = ExportSettingsHostProfile.forReviewedVersion(version);
            assertEquals(
                    "(L" + expected + ";Lcom/live2d/cubism/doc/model/exporter/CModelExportSettingDialogData;"
                            + "Lcom/live2d/cubism/doc/model/exporter/CModelExportSettingDialogData;)Z",
                    resolved.orElseThrow().dialogShow().descriptor(),
                    version);
        }
    }

    private static String expectedWindowPanel(final String version) {
        if (version.compareTo("5.0.03") < 0) return "com/live2d/ui/window/Y";
        return version.compareTo("5.3.00") < 0 ? "com/live2d/ui/window/X" : "com/live2d/ui/window/V";
    }

    @Test
    void protectedExportChooserProfileCoversAllSupportedArtifactsWithExactWindowPanel() {
        for (final var artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final var resolved = ProtectedExportChooserProfile.forArtifact(artifact);
            final ProtectedExportChooserProfile profile = resolved.orElseThrow();
            final String expectedPanel = "L" + expectedWindowPanel(version) + ";";
            final String expectedCallback = version.compareTo("5.1.00") < 0
                    ? "Lkotlin/jvm/functions/Function1;"
                    : "Lkotlin/jvm/functions/Function2;";
            assertTrue(profile.exportEntry().descriptor().contains(expectedPanel), version);
            assertTrue(profile.exportEntry().descriptor().contains(expectedCallback), version);
            assertTrue(profile.moc3Chooser().descriptor().contains(expectedPanel), version);
            assertTrue(profile.gatedChooser().descriptor().contains(expectedPanel), version);
            assertTrue(profile.moc3Continuation().descriptor().contains(expectedCallback), version);
            assertTrue(profile.gatedContinuation().descriptor().contains(expectedCallback), version);
        }
        assertTrue(ProtectedExportChooserProfile.forArtifact(
                        new dev.turboism.mapping.verification.contract.HostArtifactDigest(1L, "0".repeat(64)))
                .isEmpty());
    }
}
