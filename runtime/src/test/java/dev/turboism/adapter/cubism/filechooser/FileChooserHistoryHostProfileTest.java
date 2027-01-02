package dev.turboism.adapter.cubism.filechooser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class FileChooserHistoryHostProfileTest {

    private static final HostArtifactDigest CUBISM_52 = ReviewedHostArtifacts.CUBISM_5_2_03;
    private static final HostArtifactDigest CUBISM_53 = ReviewedHostArtifacts.CUBISM_5_3_02;
    private static final HostArtifactDigest CUBISM_5303 = ReviewedHostArtifacts.CUBISM_5_3_03;

    @Test
    void fiveTwoProfileCarriesReviewedSelectors() {
        final FileChooserHistoryHostProfile profile =
                FileChooserHistoryHostProfile.forArtifact(CUBISM_52).orElseThrow();

        assertEquals("5.2.03", profile.hostVersion());
        assertEquals("com/live2d/ui/window/n", profile.fileChooserClassInternalName());
        assertEquals(
                List.of(
                        new FileChooserHistoryHostProfile.SaveDialogMethod(
                                "c", "(Lcom/live2d/ui/window/X;)Ljava/io/File;"),
                        new FileChooserHistoryHostProfile.SaveDialogMethod(
                                "a", "(Ljava/awt/Component;Z)Ljava/io/File;")),
                profile.saveDialogMethods());
        assertEquals(
                List.of("com.live2d.cubism.doc.model.exporter.b", "com.live2d.cubism.appCtrlImpl.a"),
                profile.exportContextClassNames());
    }

    @Test
    void fiveThreeProfileSwapsAppCtrlContextClass() {
        final FileChooserHistoryHostProfile profile =
                FileChooserHistoryHostProfile.forArtifact(CUBISM_53).orElseThrow();

        assertEquals("5.3.02", profile.hostVersion());
        assertEquals(
                List.of("com.live2d.cubism.doc.model.exporter.b", "com.live2d.cubism.appCtrlImpl.al"),
                profile.exportContextClassNames());
        assertEquals(
                new FileChooserHistoryHostProfile.SaveDialogMethod("c", "(Lcom/live2d/ui/window/V;)Ljava/io/File;"),
                profile.saveDialogMethods().get(0));
    }

    @Test
    void fiveThreeZeroThreeProfileUsesItsExactVersionAndReviewedContexts() {
        final FileChooserHistoryHostProfile profile =
                FileChooserHistoryHostProfile.forArtifact(CUBISM_5303).orElseThrow();

        assertEquals("5.3.03", profile.hostVersion());
        assertEquals(
                List.of("com.live2d.cubism.doc.model.exporter.b", "com.live2d.cubism.appCtrlImpl.al"),
                profile.exportContextClassNames());
        assertEquals(
                new FileChooserHistoryHostProfile.SaveDialogMethod("c", "(Lcom/live2d/ui/window/V;)Ljava/io/File;"),
                profile.saveDialogMethods().get(0));
    }

    @Test
    void unknownArtifactIsRejected() {
        final HostArtifactDigest unknown =
                new HostArtifactDigest(1L, "0000000000000000000000000000000000000000000000000000000000000000");
        assertTrue(FileChooserHistoryHostProfile.forArtifact(unknown).isEmpty());
        assertTrue(
                FileChooserHistoryHostProfile.forArtifact(new HostArtifactDigest(CUBISM_52.size(), CUBISM_53.sha256()))
                        .isEmpty());
    }

    @Test
    void nullArtifactIsRejected() {
        assertThrows(NullPointerException.class, () -> FileChooserHistoryHostProfile.forArtifact(null));
    }

    @Test
    void profileRejectsEmptyMethodOrContextLists() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new FileChooserHistoryHostProfile("5.3.02", List.of(), List.of("com.example.ExportContext")));
        assertThrows(
                IllegalArgumentException.class,
                () -> new FileChooserHistoryHostProfile(
                        "5.3.02",
                        List.of(new FileChooserHistoryHostProfile.SaveDialogMethod("c", "()Ljava/io/File;")),
                        List.of()));
    }

    @Test
    void saveDialogMethodRequiresNonBlankParts() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new FileChooserHistoryHostProfile.SaveDialogMethod("", "()Ljava/io/File;"));
        assertThrows(
                IllegalArgumentException.class, () -> new FileChooserHistoryHostProfile.SaveDialogMethod("c", " "));
    }

    @Test
    void forArtifactReturnsSameSelectorsForEqualDigests() {
        assertEquals(
                FileChooserHistoryHostProfile.forArtifact(CUBISM_53),
                FileChooserHistoryHostProfile.forArtifact(
                        new HostArtifactDigest(CUBISM_53.size(), CUBISM_53.sha256())));
    }

    @Test
    void emptyArtifactLookupDoesNotThrow() {
        final Optional<FileChooserHistoryHostProfile> result = FileChooserHistoryHostProfile.forArtifact(
                new HostArtifactDigest(2L, "1111111111111111111111111111111111111111111111111111111111111111"));
        assertTrue(result.isEmpty());
    }

    /**
     * The reviewed dialog family and export context per release. The save-dialog descriptor was
     * read from every reviewed jar: window/Y appears only on 5.0.00–5.0.02, window/X on
     * 5.0.03–5.2.03, and window/V on the 5.3 line.
     */
    @Test
    void everyReviewedReleaseResolvesItsReviewedDialogFamily() {
        for (final var artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final FileChooserHistoryHostProfile profile =
                    FileChooserHistoryHostProfile.forArtifact(artifact).orElseThrow();

            assertEquals(version, profile.hostVersion());
            assertEquals(
                    new FileChooserHistoryHostProfile.SaveDialogMethod(
                            "c", "(Lcom/live2d/ui/window/" + expectedDialogClass(version) + ";)Ljava/io/File;"),
                    profile.saveDialogMethods().get(0),
                    version);
            assertEquals(2, profile.saveDialogMethods().size(), version);
            assertEquals(
                    List.of(
                            "com.live2d.cubism.doc.model.exporter.b",
                            "5.2.03".equals(version)
                                    ? "com.live2d.cubism.appCtrlImpl.a"
                                    : "com.live2d.cubism.appCtrlImpl.al"),
                    profile.exportContextClassNames(),
                    version);
            assertEquals("com/live2d/ui/window/n", profile.fileChooserClassInternalName(), version);
        }
    }

    private static String expectedDialogClass(final String version) {
        if (version.compareTo("5.3.00") >= 0) return "V";
        if (version.compareTo("5.0.03") < 0) return "Y";
        return "X";
    }
}
