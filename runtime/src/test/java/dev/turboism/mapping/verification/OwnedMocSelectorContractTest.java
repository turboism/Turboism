package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import dev.turboism.mapping.verification.selector.OwnedMocSelectorContract;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Pins the owned-Moc additive selector contract to the reviewed evidence sets.
 *
 * <p>All lifecycle selectors exist in both reviewed Core artifacts (5.2.03 and
 * 5.3.02) per the exported public-class observations, so one shared alias set is
 * required; the 5.2 profile never fails closed on version reads because the loader
 * uses byte-level {@code Live2DCubismCore.getMocVersion}.</p>
 */
class OwnedMocSelectorContractTest {

    @Test
    void ownedMocAliasesAreExactlyTheReviewedLifecycleSurface() {
        assertEquals(
                Set.of(
                        "cubism.core.moc.class",
                        "cubism.core.moc.instantiate",
                        "cubism.core.moc.instantiate-model",
                        "cubism.core.moc.get-native-handle",
                        "cubism.core.moc.close",
                        "cubism.core.model.get-native-handle",
                        "cubism.core.model.update",
                        "cubism.core.model.close"),
                OwnedMocSelectorContract.REQUIRED_ALIASES);
        assertEquals(8, OwnedMocSelectorContract.REQUIRED_ALIASES.size());
        assertEquals("adapter.core-model.readonly", OwnedMocSelectorContract.ADAPTER_SLICE_ID);
        assertEquals("cubism.core.owned-moc.read", OwnedMocSelectorContract.CAPABILITY_ID);
    }

    @Test
    void ownedMocAliasesAreSharedByBothReviewedProfiles() {
        final Set<String> aliases = OwnedMocSelectorContract.REQUIRED_ALIASES;
        assertFalse(
                aliases.contains("cubism.core.moc.get-moc-version"),
                "byte-level version reads must not require the 5.3.02-only CubismMoc.getMocVersion");
        assertFalse(
                aliases.contains("cubism.core.drawables.blend-modes"),
                "5.2 blend derivation must not require the 5.3.02-only blend-modes getter");
        assertTrue(aliases.contains(OwnedMocSelectorContract.MOC_INSTANTIATE));
        assertTrue(aliases.contains(OwnedMocSelectorContract.MODEL_UPDATE));
    }

    @Test
    void ownedMocSliceIsPromotedIntoTheGeneratedRosterOutsideTheStructuralSurface() {
        for (final Set<String> generated : List.of(
                CorePublicApiSelectorContract.REQUIRED_ALIASES_5_1_03,
                CorePublicApiSelectorContract.REQUIRED_ALIASES_5_2_03,
                CorePublicApiSelectorContract.REQUIRED_ALIASES_5_3_02)) {
            assertTrue(generated.containsAll(OwnedMocSelectorContract.REQUIRED_ALIASES));
        }
        final Set<String> lifecycleMethodAliases = OwnedMocSelectorContract.REQUIRED_ALIASES.stream()
                .filter(alias -> !alias.endsWith(".class"))
                .collect(java.util.stream.Collectors.toSet());
        final Set<String> partialUpdateBaseMethodAliases = Set.of(
                "cubism.core.model.create-partial-update-model-factor",
                "cubism.core.model.partial-update",
                "cubism.core.partial-update-factor.parts",
                "cubism.core.partial-update-factor.drawables",
                "cubism.core.partial-update-factor.deformers",
                "cubism.core.partial-update-factor.glues",
                "cubism.core.partial-update-factor.reset-parts",
                "cubism.core.partial-update-factor.reset-drawables",
                "cubism.core.partial-update-factor.reset-deformers",
                "cubism.core.partial-update-factor.reset-glues",
                "cubism.core.partial-update-factor.reset-all");
        final Set<String> partialUpdateOffscreenMethodAliases = Set.of(
                "cubism.core.partial-update-factor.offscreen-rendering",
                "cubism.core.partial-update-factor.reset-offscreen-rendering");

        final java.util.Map<String, Set<String>> expectedOwnedMocMethods = java.util.Map.of(
                "5.1.03",
                lifecycleMethodAliases,
                "5.2.03",
                union(lifecycleMethodAliases, partialUpdateBaseMethodAliases),
                "5.3.02",
                union(lifecycleMethodAliases, partialUpdateBaseMethodAliases, partialUpdateOffscreenMethodAliases));

        for (final var entry : expectedOwnedMocMethods.entrySet()) {
            final String profile = entry.getKey();
            final Set<String> structural = CorePublicApiSelectorContract.structuralMethodAliasesFor(profile)
                    .orElseThrow();
            final Set<String> ownedMocMethods = CorePublicApiSelectorContract.ownedMocMethodAliasesFor(profile)
                    .orElseThrow();
            assertTrue(java.util.Collections.disjoint(OwnedMocSelectorContract.REQUIRED_ALIASES, structural));
            assertTrue(java.util.Collections.disjoint(ownedMocMethods, structural));
            assertEquals(entry.getValue(), ownedMocMethods);
        }
    }

    @SafeVarargs
    private static Set<String> union(final Set<String>... sets) {
        final java.util.Set<String> merged = new java.util.HashSet<>();
        for (final Set<String> set : sets) {
            merged.addAll(set);
        }
        return Set.copyOf(merged);
    }
}
