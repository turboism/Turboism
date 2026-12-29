package dev.turboism.ui.overlay;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.OverlayContribution;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.contribution.EditorUiContributionIdentity;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class CanvasOverlayContributionProviderTest {

    @Test
    void installsReconcilesAndEnforcesHostGenerationAdmission() {
        final List<List<CanvasOverlayEntry>> installed = new ArrayList<>();
        final List<List<CanvasOverlayEntry>> reconciled = new ArrayList<>();
        final AtomicInteger closes = new AtomicInteger();

        final Registration handle = closes::incrementAndGet;
        final CanvasOverlayHostOperations host = new CanvasOverlayHostOperations() {
            @Override
            public Registration install(final List<CanvasOverlayEntry> entries) {
                installed.add(entries);
                return handle;
            }

            @Override
            public Registration reconcile(final List<CanvasOverlayEntry> entries, final Registration existing) {
                reconciled.add(entries);
                if (entries.isEmpty()) {
                    if (existing != null) {
                        existing.close();
                    }
                    return null;
                }
                return existing;
            }
        };

        final EditorUiProviderAdmission admission = EditorUiProviderAdmission.admitted(
                EditorUiFamily.OVERLAY_STATUS,
                3L,
                new EditorUiProviderAdmission.VerificationEvidence(
                        "5.3.05", 100L, "a".repeat(64), "ui-canvas-overlay"));
        final CanvasOverlayContributionProvider provider = new CanvasOverlayContributionProvider(admission, host);

        assertEquals(EditorUiFamily.OVERLAY_STATUS, provider.family());
        assertThrows(IllegalStateException.class, () -> provider.apply(2L, List.of()));
        assertThrows(IllegalStateException.class, () -> provider.reconcile(2L, List.of(), null));

        final CanvasOverlayEntry liveEntry = new CanvasOverlayEntry(new OverlayContribution("live", "canvas", 100));
        final OverlayContribution legacy = new OverlayContribution("legacy", "canvas", 120);
        final List<EditorUiContribution<?>> contributions = List.of(
                new EditorUiContribution<>(
                        new EditorUiContributionIdentity("plugin.a", EditorUiFamily.OVERLAY_STATUS, "live"),
                        100,
                        liveEntry),
                new EditorUiContribution<>(
                        new EditorUiContributionIdentity("plugin.b", EditorUiFamily.OVERLAY_STATUS, "legacy"),
                        120,
                        legacy));

        final Registration reg = provider.reconcile(3L, contributions, null);
        assertSame(handle, reg);
        assertEquals(1, installed.size());
        assertEquals(2, installed.get(0).size());
        assertSame(liveEntry, installed.get(0).get(0));
        assertEquals("legacy", installed.get(0).get(1).id());

        // Reconcile to empty closes existing handle.
        assertNull(provider.reconcile(3L, List.of(), reg));
        assertEquals(1, reconciled.size());
        assertEquals(1, closes.get());
    }
}
