package dev.turboism.adapter.cubism.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.core.composition.GeneratedCoreStructuralCallSites;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import java.util.Arrays;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GeneratedCoreSelectorContractTest {

    @Test
    void generatedContractBindsTheExactProfileSets() {
        assertEquals(
                "fde0afd28b01c2deae26203587fa35d22e3a1a0504ba23198ad1f6115e9c82a0",
                CorePublicApiSelectorContract.SELECTOR_ROSTER_SHA256);
        assertEquals(9, CorePublicApiSelectorContract.VERSION_PROBE_ALIASES.size());
        assertEquals(44, CorePublicApiSelectorContract.COMMON_STRUCTURAL_ALIASES.size());
        assertEquals(
                62,
                CorePublicApiSelectorContract.requiredAliasesFor("5.1.03")
                        .orElseThrow()
                        .size());
        assertEquals(
                Set.of("cubism.core.owned-moc.read", CorePublicApiSelectorContract.DRAWABLE_GEOMETRY_CAPABILITY_ID),
                CorePublicApiSelectorContract.capabilityIdsFor("5.1.03").orElseThrow());
        assertFalse(CorePublicApiSelectorContract.capabilityIdsFor("5.1.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.DEFORMER_GLUE_GEOMETRY_CAPABILITY_ID));
        assertFalse(CorePublicApiSelectorContract.requiredAliasesFor("5.1.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_GET_GLUES));
        assertEquals(
                92,
                CorePublicApiSelectorContract.requiredAliasesFor("5.2.03")
                        .orElseThrow()
                        .size());
        assertEquals(
                107,
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                        .orElseThrow()
                        .size());
        assertEquals(
                55,
                CorePublicApiSelectorContract.structuralMethodAliasesFor("5.2.03")
                        .orElseThrow()
                        .size());
        assertEquals(
                67,
                CorePublicApiSelectorContract.structuralMethodAliasesFor("5.3.02")
                        .orElseThrow()
                        .size());
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS));
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_GET_RENDER_ORDERS));
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_GET_OFFSCREEN_RENDERING));
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.2.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_PARTIAL_UPDATE));
        assertFalse(CorePublicApiSelectorContract.requiredAliasesFor("5.2.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS));
        assertFalse(CorePublicApiSelectorContract.requiredAliasesFor("5.2.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_GET_OFFSCREEN_RENDERING));
        assertFalse(CorePublicApiSelectorContract.requiredAliasesFor("5.1.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_PARTIAL_UPDATE));
        assertEquals(
                18,
                CorePublicApiSelectorContract.ownedMocMethodAliasesFor("5.2.03")
                        .orElseThrow()
                        .size());
        assertEquals(
                20,
                CorePublicApiSelectorContract.ownedMocMethodAliasesFor("5.3.02")
                        .orElseThrow()
                        .size());
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MOC_INSTANTIATE));
        assertFalse(CorePublicApiSelectorContract.structuralMethodAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MOC_INSTANTIATE));
        assertFalse(CorePublicApiSelectorContract.structuralMethodAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_UPDATE));
        assertFalse(CorePublicApiSelectorContract.structuralMethodAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_PARTIAL_UPDATE));
    }

    @Test
    void newCoreReusesTheCompleteReviewed53SelectorShape() {
        assertEquals(
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02"),
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.04"));
        // The byte-identical 5.3.00-5.3.03 Core carries the same reviewed selector shape.
        assertEquals(
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02"),
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.00"));
        assertEquals(
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02"),
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.01"));
        assertEquals(
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02"),
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.03"));
        assertEquals(
                "cubism-core-public-5.3.04",
                CorePublicApiSelectorContract.providerIdFor("5.3.04").orElseThrow());
    }

    @Test
    void generatedContractRoutesOnlySupportedExactProfiles() {
        assertEquals(
                "cubism-core-public-5.2.03",
                CorePublicApiSelectorContract.providerIdFor("5.2.03").orElseThrow());
        assertEquals(
                "cubism-core-public-5.3.02",
                CorePublicApiSelectorContract.providerIdFor("5.3.02").orElseThrow());
        assertTrue(CorePublicApiSelectorContract.providerIdFor("5.3").isEmpty());
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.4").isEmpty());
    }

    @Test
    void structuralProjectorUsesPreboundCallSiteBundle() throws Exception {
        assertEquals(
                Set.of("callSites", "profileAliases"),
                Arrays.stream(CoreStructuralProjector.class.getDeclaredFields())
                        .map(java.lang.reflect.Field::getName)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(
                GeneratedCoreStructuralCallSites.class,
                CoreStructuralProjector.class.getDeclaredField("callSites").getType());
    }

    @Test
    void generatedSetsRemainImmutable() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> CorePublicApiSelectorContract.REQUIRED_ALIASES_5_2_03.add("bad"));
    }
}
