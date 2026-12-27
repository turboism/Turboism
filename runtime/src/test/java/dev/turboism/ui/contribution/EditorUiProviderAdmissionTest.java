package dev.turboism.ui.contribution;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EditorUiFamily;
import dev.turboism.ui.host.RuntimeEditorUiHostLifecycle;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class EditorUiProviderAdmissionTest {

    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);

    @Test
    void admittedProviderRequiresExactEvidenceAndCurrentHostGeneration() {
        EditorUiProviderAdmission.VerificationEvidence evidence =
                new EditorUiProviderAdmission.VerificationEvidence("5.3.02", 42, SHA_A, "adapter.editor-ui.menu");
        EditorUiProviderAdmission admission = EditorUiProviderAdmission.admitted(EditorUiFamily.MENU, 7, evidence);

        assertEquals(7, admission.hostGeneration());
        assertEquals(evidence, admission.verificationEvidence().orElseThrow());
        assertTrue(admission.isAdmittedTo(7));
        assertFalse(admission.isAdmittedTo(8));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorUiProviderAdmission(
                        EditorUiFamily.MENU,
                        EditorUiProviderAdmission.Status.ADMITTED,
                        0,
                        Optional.of(evidence),
                        Optional.empty(),
                        Optional.empty()));
    }

    @Test
    void safeModeProviderNeverReconcilesReadyFamily() {
        RuntimeEditorUiHostLifecycle lifecycle = new RuntimeEditorUiHostLifecycle();
        EditorUiContributionAuthority authority = new EditorUiContributionAuthority(lifecycle);
        EditorUiProviderAdmission safeModeAdmission =
                EditorUiProviderAdmission.safeMode(EditorUiFamily.MENU, "ui.menu.mapping-not-verified");
        EditorUiContributionProvider provider = new EditorUiContributionProvider() {
            @Override
            public EditorUiFamily family() {
                return EditorUiFamily.MENU;
            }

            @Override
            public EditorUiProviderAdmission admission() {
                return safeModeAdmission;
            }

            @Override
            public Registration apply(long hostGeneration, List<EditorUiContribution<?>> contributions) {
                throw new IllegalStateException("Editor UI provider is unavailable for " + EditorUiFamily.MENU);
            }
        };
        authority.installProvider(provider);
        long generation = lifecycle.connecting().generation();
        lifecycle.ready(generation, Set.of(EditorUiFamily.MENU));
        authority.contribute(new EditorUiContribution<>(
                new EditorUiContributionIdentity("plugin", EditorUiFamily.MENU, "menu"), 0, "menu"));

        assertFalse(provider.admission().isAdmitted());
        assertEquals(
                EditorUiContributionFailure.Code.MAPPING_NOT_VERIFIED,
                authority.lastFailure(EditorUiFamily.MENU).orElseThrow().code());
    }

    @Test
    void safeModeDiagnosticMustBeBoundedAndSanitized() {
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorUiProviderAdmission.safeMode(
                        EditorUiFamily.MENU,
                        EditorUiContributionFailure.Code.HOST_UNSUPPORTED,
                        "private path: /host/user/file"));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorUiProviderAdmission.safeMode(
                        EditorUiFamily.MENU, EditorUiContributionFailure.Code.HOST_UNSUPPORTED, "x".repeat(129)));
    }
}
