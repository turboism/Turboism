package dev.turboism.sdk.cubism.skinning;

import dev.turboism.sdk.CubismEditor;
import java.util.List;

/** Creates native Glue Skinning inside one standalone Editor Undo group. */
@CubismEditor
public interface SkinningService {
    /** Reports native availability and connected rotation chains on the active model. */
    Inspection inspect();

    /** Applies existing mesh geometry to a parent-first rotation chain without dialogs. */
    List<String> apply(String artMeshId, List<String> rotationDeformerIds);

    /** Keeps hosts without a native provider compatible with this optional service. */
    static SkinningService unavailable() {
        return new SkinningService() {
            @Override
            public Inspection inspect() {
                return new Inspection(false, List.of(), List.of(), List.of());
            }

            @Override
            public List<String> apply(final String artMeshId, final List<String> rotationDeformerIds) {
                throw new UnsupportedOperationException();
            }
        };
    }

    /** Carries detached identities; Glue identities do not prove Skinning provenance. */
    record Inspection(
            boolean available, List<String> artMeshIds, List<List<String>> rotationChains, List<String> glueIds) {
        public Inspection {
            artMeshIds = List.copyOf(artMeshIds);
            rotationChains = rotationChains.stream().map(List::copyOf).toList();
            glueIds = List.copyOf(glueIds);
        }
    }
}
