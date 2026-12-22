package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.turboism.adapter.cubism.HostSnapshotSource.HostArtMesh;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostDeformer;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostDocument;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostModel;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostParameter;
import dev.turboism.adapter.cubism.HostSnapshotSource.HostSelection;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DeformerType;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.ModelSnapshot;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ImmutableSnapshotFactoryTest {

    private final ImmutableSnapshotFactory factory = new ImmutableSnapshotFactory();

    @Test
    void runtimeReusesProjectedModelSnapshotWhenDocumentModelMatches() {
        final HostModel hostModel = hostModel("model-1");
        final HostDocument hostDocument = new HostDocument(
                "doc-1",
                "Model Doc",
                DocumentKind.MODEL,
                "models/doc-1.cmo3",
                Optional.empty(),
                Optional.empty(),
                Optional.of(hostModel),
                Optional.empty());

        final CubismRuntimeSnapshot snapshot = factory.runtime(
                Optional.empty(), Optional.of(hostDocument), Optional.of(hostModel), HostSelection.empty());

        final ModelSnapshot topLevelModel = snapshot.model().orElseThrow();
        final ModelSnapshot documentModel =
                snapshot.document().orElseThrow().model().orElseThrow();
        assertSame(
                topLevelModel,
                documentModel,
                "document.model() must reuse the single projected ModelSnapshot instance");
    }

    @Test
    void runtimeProjectsDocumentModelSeparatelyWhenModelsDiffer() {
        final HostModel documentHostModel = hostModel("model-doc");
        final HostModel activeHostModel = hostModel("model-active");
        final HostDocument hostDocument = new HostDocument(
                "doc-1",
                "Model Doc",
                DocumentKind.MODEL,
                "models/doc-1.cmo3",
                Optional.empty(),
                Optional.empty(),
                Optional.of(documentHostModel),
                Optional.empty());

        final CubismRuntimeSnapshot snapshot = factory.runtime(
                Optional.empty(), Optional.of(hostDocument), Optional.of(activeHostModel), HostSelection.empty());

        final ModelSnapshot topLevelModel = snapshot.model().orElseThrow();
        final ModelSnapshot documentModel =
                snapshot.document().orElseThrow().model().orElseThrow();
        assertNotSame(topLevelModel, documentModel);
        assertEquals("model-active", topLevelModel.modelId());
        assertEquals("model-doc", documentModel.modelId());
    }

    private static HostModel hostModel(final String modelId) {
        return new HostModel(
                modelId,
                modelId,
                List.of(new HostParameter("param-1", "Param 1", 0.0, 0.0, -30.0, 30.0, true, true)),
                List.of(new HostArtMesh("mesh-1", "Mesh 1", Optional.empty(), true, true)),
                List.of(new HostDeformer("def-1", "Deformer 1", DeformerType.WARP, Optional.empty(), List.of())));
    }
}
