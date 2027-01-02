package dev.turboism.adapter.cubism.editor.object.composition;

import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.ColorComposition;

/**
 * Prebound host call-site helper for reading ArtMesh and ArtPath color and alpha compositions.
 *
 * <p>Lives in the zero-dependency {@code editor.object.composition} leaf package so read call-site
 * tables and projection facades share one binding and decoding path.
 */
public final class EditorCompositionReadSupport {

    private static final String ART_MESH_ALPHA_COMPOSITION = "cubism.editor-model.art-mesh-source.alpha-composition";
    private static final String ART_MESH_COLOR_COMPOSITION = "cubism.editor-model.art-mesh-source.color-composition";
    private static final String ART_PATH_COLOR_COMPOSITION = "cubism.editor-model.art-path-source.color-composition";

    private final VerifiedMethodCallSite artMeshSourceAlphaComposition;
    private final VerifiedMethodCallSite artMeshSourceColorComposition;
    private final VerifiedMethodCallSite artPathSourceColorComposition;

    private EditorCompositionReadSupport(final VerifiedCallSiteBundle bundle) {
        this.artMeshSourceAlphaComposition = bundle.bindOptional(ART_MESH_ALPHA_COMPOSITION);
        this.artMeshSourceColorComposition = bundle.bindOptional(ART_MESH_COLOR_COMPOSITION);
        this.artPathSourceColorComposition = bundle.bindOptional(ART_PATH_COLOR_COMPOSITION);
    }

    /**
     * Binds optional ArtMesh and ArtPath composition read call sites from a shared bundle.
     *
     * @param bundle prebound call-site bundle owned by the enclosing read facade
     * @return composition read helper backed by {@code bundle}
     */
    public static EditorCompositionReadSupport bind(final VerifiedCallSiteBundle bundle) {
        return new EditorCompositionReadSupport(bundle);
    }

    /**
     * Reports whether this host exposes an ArtMesh color composition getter.
     *
     * @return {@code true} when {@code cubism.editor-model.art-mesh-source.color-composition} is bound
     */
    public boolean hasArtMeshColorComposition() {
        return artMeshSourceColorComposition != null;
    }

    /**
     * Decodes an ArtMesh's host color composition.
     *
     * @param artMeshSource native ArtMesh source object
     * @return decoded {@link ColorComposition}
     */
    public ColorComposition artMeshColorComposition(final Object artMeshSource) {
        final Object composition = require(artMeshSourceColorComposition, ART_MESH_COLOR_COMPOSITION)
                .invoke(artMeshSource);
        return EditorCompositionCodec.decodeColorComposition(composition);
    }

    /**
     * Reports whether this host exposes an ArtMesh alpha composition getter.
     *
     * @return {@code true} when {@code cubism.editor-model.art-mesh-source.alpha-composition} is bound
     */
    public boolean hasArtMeshAlphaComposition() {
        return artMeshSourceAlphaComposition != null;
    }

    /**
     * Decodes an ArtMesh's host alpha composition.
     *
     * @param artMeshSource native ArtMesh source object
     * @return decoded {@link AlphaComposition}
     */
    public AlphaComposition artMeshAlphaComposition(final Object artMeshSource) {
        final Object composition = require(artMeshSourceAlphaComposition, ART_MESH_ALPHA_COMPOSITION)
                .invoke(artMeshSource);
        return EditorCompositionCodec.decodeAlphaComposition(composition);
    }

    /**
     * Decodes an ArtPath's host color composition.
     *
     * @param artPathSource native ArtPath source object
     * @return decoded {@link ColorComposition}
     */
    public ColorComposition artPathColorComposition(final Object artPathSource) {
        final Object composition = require(artPathSourceColorComposition, ART_PATH_COLOR_COMPOSITION)
                .invoke(artPathSource);
        return EditorCompositionCodec.decodeColorComposition(composition);
    }

    /**
     * Derives an ArtPath's legacy {@link BlendMode} from its host color composition.
     *
     * @param artPathSource native ArtPath source object
     * @return derived {@link BlendMode}
     */
    public BlendMode artPathBlendMode(final Object artPathSource) {
        return EditorCompositionCodec.toBlendMode(artPathColorComposition(artPathSource));
    }

    private static VerifiedMethodCallSite require(final VerifiedMethodCallSite site, final String alias) {
        if (site == null) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "Verified host selector is unavailable in the access plan.",
                    null);
        }
        return site;
    }
}
