/**
 * Read-only bidirectional object reference graph and revision-anchored deletion impact preview
 * contracts for {@link dev.turboism.sdk.cubism.model.CubismModel}.
 *
 * <p>Callers inspect incoming and outgoing dependencies across parts, ArtMeshes, deformers,
 * clipping masks, glues, aliases, parameters, and physics groups via {@link
 * ModelObjectReferenceGraph#queryRelations(ModelReferenceQuery)} or {@link
 * dev.turboism.sdk.cubism.model.ModelObjectService#queryRelations(ModelReferenceQuery)}, and
 * evaluate categorized delete impacts before committing destructive changes via {@link
 * ModelObjectReferenceGraph#previewDelete(ModelObjectDeletePreviewRequest, java.util.Optional)} or
 * {@link
 * dev.turboism.sdk.cubism.model.ModelObjectService#previewDelete(ModelObjectDeletePreviewRequest)}.
 */
package dev.turboism.sdk.cubism.model.relations;
