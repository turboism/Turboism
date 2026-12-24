package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.mesh.MeshMirrorHostProfile;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Offline unit tests verifying version-aware host-symbol lookups across reviewed Cubism versions. */
final class VersionedHostSymbolConsumersTest {

    @Test
    void optionalHostSymbolReturnsEmptyOnAbsentVersionsAndConcreteNamesOnPresentVersions() {
        // Model template symbols were introduced in 5.1.00.
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.0.00", "chooserView")
                .isEmpty());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.0.06", "chooserView")
                .isEmpty());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.1.00", "chooserView")
                .isPresent());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.3.05", "chooserView")
                .isPresent());

        // PSD import mode enum was introduced in 5.3.01.
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.0.00", "psdImportModeClass")
                .isEmpty());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.3.00", "psdImportModeClass")
                .isEmpty());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.3.01", "psdImportModeClass")
                .isPresent());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.3.05", "psdImportModeClass")
                .isPresent());

        // Edit API dispatch / toggle owners are absent on 5.0.00..5.0.06.
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.0.00", "dispatchOwner")
                .isEmpty());
        assertTrue(
                ReviewedResourceTable.optionalHostSymbol("5.0.00", "buildOwner").isEmpty());
        assertTrue(ReviewedResourceTable.optionalHostSymbol("5.3.05", "dispatchOwner")
                .isPresent());
        assertTrue(
                ReviewedResourceTable.optionalHostSymbol("5.3.05", "buildOwner").isPresent());

        // Synthetic generated owners are explicitly tagged as synthetic.
        assertEquals(
                "true",
                ReviewedResourceTable.hostSymbol("5.3.05", "nonInteractiveSkinningCore.generatedOwner.synthetic"));
        assertEquals(
                "true", ReviewedResourceTable.hostSymbol("5.3.05", "nonInteractiveSkinningCore.lookupOwner.synthetic"));
    }

    @Test
    void hostSymbolValuesCollectsAllNonNullValuesAcrossReviewedVersions() {
        final Set<String> chooserViews = ReviewedResourceTable.hostSymbolValues("chooserView");
        assertFalse(chooserViews.isEmpty());
        final Set<String> psdModes = ReviewedResourceTable.hostSymbolValues("psdImportModeClass");
        assertFalse(psdModes.isEmpty());
        final Set<String> dragCallers4 = ReviewedResourceTable.hostSymbolValues("pointMoveDragCallers4");
        assertFalse(dragCallers4.isEmpty());
    }

    @Test
    void meshMirrorHostProfileResolvesVersionSpecificLinkedDeletionWithoutEagerInitFailure() {
        final MeshMirrorHostProfile p5000 =
                MeshMirrorHostProfile.forReviewedVersion("5.0.00").orElseThrow();
        final MeshMirrorHostProfile p5203 =
                MeshMirrorHostProfile.forReviewedVersion("5.2.03").orElseThrow();
        final MeshMirrorHostProfile p5304 =
                MeshMirrorHostProfile.forReviewedVersion("5.3.04").orElseThrow();
        assertNotNull(p5000.linkedDeletion());
        assertNotNull(p5000.linkedDeletion().pointActionOwner());
        assertNotNull(p5203.linkedDeletion());
        assertNotNull(p5203.linkedDeletion().pointActionOwner());
        assertNull(p5304.linkedDeletion(), "5.3.x ships native linked deletion");
    }

    @Test
    void warpDeformEditAccelerationOmitsAbsentCatalogSymbolsCleanly() {
        final var table = ReviewedResourceTable.load("warp-deform-edit-acceleration");
        final List<String> v5000 = table.get("5.0.00");
        final List<String> v5100 = table.get("5.1.00");
        final List<String> v5300 = table.get("5.3.00");
        assertTrue(v5000.size() < v5100.size(), "5.0.00 omits canvasControllerHelper");
        assertTrue(v5100.size() < v5300.size(), "5.3.00 adds warpHelperD and warpHelperF");
    }
}
