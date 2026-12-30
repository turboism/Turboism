package dev.turboism.adapter.cubism.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class GeneratedCorePublicApiCatalogTest {

    private static final String MODEL = "com.live2d.sdk.cubism.core.CubismModel";
    private static final String PARAMETER = "com.live2d.sdk.cubism.core.CubismParameterView";

    @Test
    void catalogBindsTheCompleteClassifiedRoster() {
        final List<GeneratedCorePublicApiCatalog.Member> members = GeneratedCorePublicApiCatalog.members();

        // Closed compatibility contract: read-only Core public API catalog generated for frozen host
        // Cubism Core releases (5.2.03 / 5.3.02); exact counts and SHA-256 guard against silent API drift.
        assertEquals(240, members.size());
        assertEquals(
                177L,
                members.stream().filter(member -> member.supports("5.2.03")).count());
        assertEquals(
                237L,
                members.stream().filter(member -> member.supports("5.3.02")).count());
        assertEquals(
                "23316096c640d8099ff8259d18da3e3406e7cb4045f433934dfb8f333cd4a267",
                GeneratedCorePublicApiCatalog.CLASSIFIED_ROSTER_SHA256);

        final HashSet<String> identities = new HashSet<>();
        for (GeneratedCorePublicApiCatalog.Member member : members) {
            assertTrue(
                    identities.add(member.owner() + "#" + member.kind() + "#" + member.name() + member.descriptor()));
        }
        assertThrows(UnsupportedOperationException.class, () -> members.add(members.get(0)));
    }

    @Test
    void lookupNormalizesVersionClassificationAndLifecycle() {
        final GeneratedCorePublicApiCatalog.Member setValue = GeneratedCorePublicApiCatalog.find(
                        "5.2.03", PARAMETER, "setValue", "(F)V")
                .orElseThrow();

        assertEquals(GeneratedCorePublicApiCatalog.Category.MODEL_WRITE, setValue.category());
        assertEquals(GeneratedCorePublicApiCatalog.Exposure.MODEL, setValue.exposure());
        assertEquals(GeneratedCorePublicApiCatalog.Lifecycle.BEFORE_ON_AFTER, setValue.lifecycle());

        final GeneratedCorePublicApiCatalog.Member close = GeneratedCorePublicApiCatalog.find(
                        "5.3.02", MODEL, "close", "()V")
                .orElseThrow();
        assertEquals(GeneratedCorePublicApiCatalog.Category.RUNTIME_INTERNAL, close.category());
        assertEquals(GeneratedCorePublicApiCatalog.Exposure.INTERNAL, close.exposure());
    }

    @Test
    void lookupFailsClosedForVersionOnlyMembers() {
        final String descriptor = "()Lcom/live2d/sdk/cubism/core/CubismOffscreenRendering;";

        assertFalse(GeneratedCorePublicApiCatalog.find("5.2.03", MODEL, "getOffscreenRendering", descriptor)
                .isPresent());
        assertTrue(GeneratedCorePublicApiCatalog.find("5.3.02", MODEL, "getOffscreenRendering", descriptor)
                .isPresent());
    }
}
