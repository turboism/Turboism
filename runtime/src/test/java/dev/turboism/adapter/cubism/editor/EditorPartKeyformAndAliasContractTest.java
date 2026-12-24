package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.OrdinaryKeyformWriteSupport;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorPartKeyformAndAliasContractTest {

    @Test
    void partAndAlias53ContractsDegradeGracefullyOn5203() {
        final VerifiedMemberResolver resolver5203 = TestVerifiedResolvers.create(
                "5.2.03",
                "adapter.editor-model.readwrite",
                Set.of(
                        "cubism.editor-model.read",
                        "cubism.editor-history.read",
                        EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                        EditorPartTreeSelectorContract.CAPABILITY_ID),
                EditorTestFixtures.hierarchySelectors(),
                EditorTestFixtures.Host.class.getClassLoader());

        final EditorTestFixtures.ModelSource source = new EditorTestFixtures.ModelSource();
        final EditorTestFixtures.PartSource partSource = new EditorTestFixtures.PartSource("PartClip");
        final EditorTestFixtures.HostPart hostPart = new EditorTestFixtures.HostPart("PartClip", partSource);
        source.sources.add(partSource);
        source.model = new EditorTestFixtures.Model();
        source.model.parts.add(hostPart);
        final EditorTestFixtures.Document doc = new EditorTestFixtures.Document(source);
        EditorTestFixtures.Host.install(new Object() {
            @SuppressWarnings("unused")
            final EditorTestFixtures.Document document = doc;
        });

        final EditorBackedCubismModelAccess access = new EditorBackedCubismModelAccess(resolver5203, "session-52");
        final Part part = access.active().parts().find(new PartId("PartClip"));

        assertThrows(UnsupportedOperationException.class, part::blendMode);
        assertThrows(UnsupportedOperationException.class, () -> part.setColorComposition(ColorComposition.MULTIPLY));
        assertThrows(UnsupportedOperationException.class, part::authoringSnapshot);
        assertThrows(UnsupportedOperationException.class, () -> part.ordinaryKeyform(List.of()));
        assertEquals(
                OrdinaryKeyformWriteSupport.Check.ABSENT,
                part.ordinaryKeyformWriteSupport().writerSelectors());

        assertThrows(UnsupportedOperationException.class, () -> access.active().aliases());
    }
}
