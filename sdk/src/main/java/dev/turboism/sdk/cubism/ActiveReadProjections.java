package dev.turboism.sdk.cubism;

import dev.turboism.sdk.CubismEditor;
import java.util.Optional;

/**
 * Shared active-document projection helpers.
 *
 * <p>Projection helpers used by {@link CubismFacade} and
 * {@link dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService}
 * default methods so the derived-read logic has a single source of truth.
 * This public helper is included in the reviewed SDK surface; it does not grant
 * host access beyond the supplied snapshots.</p>
 */
@CubismEditor
public final class ActiveReadProjections {

    private ActiveReadProjections() {}

    /**
     * Animation file owning the active ANIMATION_SCENE document, when present.
     *
     * @param document the document
     * @return an optional animation of
     */
    public static Optional<AnimationSnapshot> animationOf(final Optional<DocumentSnapshot> document) {
        return document.flatMap(DocumentSnapshot::animation);
    }

    /**
     * The active document only when it is a layered image/PSD document.
     *
     * @param document the document
     * @return an optional image document of
     */
    public static Optional<DocumentSnapshot> imageDocumentOf(final Optional<DocumentSnapshot> document) {
        return document.filter(DocumentSnapshot::isImageDocument);
    }

    /**
     * Project entry owning the active document, when both are present and linked.
     *
     * @param project the project
     * @param document the document
     * @return an optional project content of
     */
    public static Optional<ProjectContentSnapshot> projectContentOf(
            final Optional<ProjectSnapshot> project, final Optional<DocumentSnapshot> document) {
        return document.flatMap(doc -> doc.contentId())
                .flatMap(contentId -> project.flatMap(item -> item.content(contentId)));
    }
}
