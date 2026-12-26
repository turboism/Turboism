package dev.turboism.plugin.psd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot;
import dev.turboism.sdk.cubism.clipmask.PsdClipMaskDocumentSnapshot.PsdLayerSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.ui.UserFileAccessService;
import dev.turboism.sdk.ui.UserFileError;
import dev.turboism.sdk.ui.UserFileErrorCode;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileReadResult;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class PsdSourcesTest {

    private static final ArtMeshId FACE_MESH = new ArtMeshId("ArtMeshFace");
    private static final ArtMeshId BLUSH_MESH = new ArtMeshId("ArtMeshBlush");
    private static final ArtMeshId FALLBACK_MESH = new ArtMeshId("ArtMeshFallback");

    @Test
    void emptySelectionReturnsAllDocumentsAndRejectsStaleIds() {
        final PsdClipMaskDocumentSnapshot docA = new PsdClipMaskDocumentSnapshot(
                "doc-a", "parts/face.psd", List.of(layer("l1", "Face", List.of(FACE_MESH))));
        final PsdClipMaskDocumentSnapshot docB =
                new PsdClipMaskDocumentSnapshot("doc-b", "parts/hair.psd", List.of(layer("l2", "Hair", List.of())));
        final List<PsdClipMaskDocumentSnapshot> all = List.of(docA, docB);

        assertEquals(all, new PsdSources(Set.of(), List.of()).resolve(all, List.of()));
        assertEquals(List.of(docB), new PsdSources(Set.of("doc-b"), List.of()).resolve(all, List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PsdSources(Set.of("missing-doc"), List.of()).resolve(all, List.of()));
    }

    @Test
    void rejectsMoreThanMaxExternalFiles() {
        final List<PsdClipMaskDocumentSnapshot> tooMany = new ArrayList<>();
        for (int i = 0; i <= PsdSources.MAX_FILES; i++) {
            tooMany.add(new PsdClipMaskDocumentSnapshot("ext-" + i, "file-" + i + ".psd", List.of()));
        }
        assertThrows(IllegalArgumentException.class, () -> new PsdSources(Set.of(), tooMany));
    }

    @Test
    void externalPsdBindsLayersFromMatchingModelDocumentOrFallbackDrawables() {
        final PsdClipMaskDocumentSnapshot modelDoc = new PsdClipMaskDocumentSnapshot(
                "doc-face",
                "folder/face.psd",
                List.of(layer("m1", "Face", List.of(FACE_MESH)), layer("m2", "Blush", List.of(BLUSH_MESH))));
        final PsdClipMaskDocumentSnapshot externalMatched = new PsdClipMaskDocumentSnapshot(
                "external:0:face.psd",
                "face.psd",
                List.of(layer("e1", "Face", List.of()), layer("e2", "Blush", List.of())));

        final List<PsdClipMaskDocumentSnapshot> resolvedMatched =
                new PsdSources(Set.of(), List.of(externalMatched)).resolve(List.of(modelDoc), List.of());
        assertEquals(1, resolvedMatched.size());
        assertEquals(List.of(FACE_MESH), resolvedMatched.get(0).layers().get(0).artMeshIds());
        assertEquals(List.of(BLUSH_MESH), resolvedMatched.get(0).layers().get(1).artMeshIds());

        // When no model PSD matches the filename, bind by unique drawable name.
        final Drawable fallbackDrawable = (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> FALLBACK_MESH;
                    case "name" -> "LooseLayer";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final PsdClipMaskDocumentSnapshot externalUnmatched = new PsdClipMaskDocumentSnapshot(
                "external:1:other.psd", "other.psd", List.of(layer("e3", "LooseLayer", List.of())));
        final List<PsdClipMaskDocumentSnapshot> resolvedFallback =
                new PsdSources(Set.of(), List.of(externalUnmatched)).resolve(List.of(), List.of(fallbackDrawable));
        assertEquals(
                List.of(FALLBACK_MESH), resolvedFallback.get(0).layers().get(0).artMeshIds());
    }

    @Test
    void readSanitizesParentSegmentsAndRejectsTruncatedOrEmptyReads() {
        final PsdLayerSnapshot sampleLayer = layer("l1", "Face", List.of());
        final UserFileHandle handle = (UserFileHandle) Proxy.newProxyInstance(
                UserFileHandle.class.getClassLoader(),
                new Class<?>[] {UserFileHandle.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "displayName" -> "../face.psd";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final UserFileAccessService okService =
                stubService(new UserFileReadResult<>(Optional.of(List.of(sampleLayer)), Optional.empty(), false));

        final PsdClipMaskDocumentSnapshot snapshot = PsdSources.read(okService, handle, 2);
        assertEquals("external:2:../face.psd", snapshot.documentId());
        assertEquals("_/face.psd", snapshot.relativePath());
        assertEquals(List.of(sampleLayer), snapshot.layers());

        final UserFileAccessService truncatedService =
                stubService(new UserFileReadResult<>(Optional.of(List.of(sampleLayer)), Optional.empty(), true));
        assertThrows(IllegalArgumentException.class, () -> PsdSources.read(truncatedService, handle, 0));

        final UserFileAccessService emptyService = stubService(new UserFileReadResult<>(
                Optional.empty(),
                Optional.of(new UserFileError(UserFileErrorCode.RUNTIME_UNAVAILABLE, "unavailable")),
                false));
        assertThrows(IllegalArgumentException.class, () -> PsdSources.read(emptyService, handle, 0));
    }

    private static PsdLayerSnapshot layer(final String id, final String name, final List<ArtMeshId> meshes) {
        return new PsdLayerSnapshot(id, name, true, false, meshes, Optional.empty(), List.of());
    }

    private static UserFileAccessService stubService(final UserFileReadResult<List<PsdLayerSnapshot>> psdResult) {
        return (UserFileAccessService) Proxy.newProxyInstance(
                UserFileAccessService.class.getClassLoader(),
                new Class<?>[] {UserFileAccessService.class},
                (proxy, method, args) -> {
                    if ("readPsdLayers".equals(method.getName())) {
                        return CompletableFuture.completedFuture(psdResult);
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }
}
