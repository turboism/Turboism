package dev.turboism.adapter.cubism.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GeneratedCoreSelectorContractTest {

    @Test
    void generatedContractBindsTheExactProfileSets() {
        assertEquals(
                "debfe4c4d77d776a5ada74f7036a78d7d91acfa4ec61daaaea4063162f18ad8c",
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
                80,
                CorePublicApiSelectorContract.requiredAliasesFor("5.2.03")
                        .orElseThrow()
                        .size());
        assertEquals(
                82,
                CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                        .orElseThrow()
                        .size());
        assertEquals(
                55,
                CorePublicApiSelectorContract.structuralMethodAliasesFor("5.2.03")
                        .orElseThrow()
                        .size());
        assertEquals(
                57,
                CorePublicApiSelectorContract.structuralMethodAliasesFor("5.3.02")
                        .orElseThrow()
                        .size());
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS));
        assertTrue(CorePublicApiSelectorContract.requiredAliasesFor("5.3.02")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.MODEL_GET_RENDER_ORDERS));
        assertFalse(CorePublicApiSelectorContract.requiredAliasesFor("5.2.03")
                .orElseThrow()
                .contains(CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS));
        assertEquals(
                7,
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
    void structuralCallSitesUseOneGeneratedAliasMap() throws Exception {
        assertEquals(
                Set.of("callSites", "closed"),
                Arrays.stream(CoreCallSiteTable.class.getDeclaredFields())
                        .map(java.lang.reflect.Field::getName)
                        .collect(java.util.stream.Collectors.toSet()));
        assertEquals(
                Map.class, CoreCallSiteTable.class.getDeclaredField("callSites").getType());
    }

    @Test
    void generatedSetsRemainImmutable() {
        assertThrows(
                UnsupportedOperationException.class,
                () -> CorePublicApiSelectorContract.REQUIRED_ALIASES_5_2_03.add("bad"));
    }
}
