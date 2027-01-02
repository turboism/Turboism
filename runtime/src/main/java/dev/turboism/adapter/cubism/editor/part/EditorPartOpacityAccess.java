package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.EditorObjectBindingReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess;
import dev.turboism.adapter.cubism.editor.object.MorphTargetOwnerLookup;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import java.util.List;

/** Exact, generation-bound Editor authoring projection for Part opacity. */
public final class EditorPartOpacityAccess {

    /**
     * Bound editor Part source and live instance tuple.
     *
     * @param id part identifier
     * @param source host part source object
     * @param part live host part instance
     */
    public record PartBinding(PartId id, Object source, Object part) {}

    private final EditorPartOpacityContext context;
    private final EditorPartOpacityReadSupport readSupport;
    private final EditorPartOpacityWriteOps writeOps;
    private final EditorPartOpacityKeyframeSync keyframeSync;

    /**
     * Creates a new editor part opacity access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param structureAccess structure access
     * @param morphTargetAccess morph target access
     * @param hierarchyEditAccess hierarchy edit access
     * @param authoringWriter authoring writer
     */
    public EditorPartOpacityAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorPartStructureAccess structureAccess,
            final MorphTargetOwnerLookup morphTargetAccess,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, structureAccess, morphTargetAccess, hierarchyEditAccess, authoringWriter, null);
    }

    /**
     * Creates a new editor part opacity access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param structureAccess structure access
     * @param morphTargetAccess morph target access
     * @param hierarchyEditAccess hierarchy edit access
     * @param authoringWriter authoring writer
     * @param bindingReads binding reads
     */
    public EditorPartOpacityAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorPartStructureAccess structureAccess,
            final MorphTargetOwnerLookup morphTargetAccess,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringWriter authoringWriter,
            final EditorObjectBindingReadAccess bindingReads) {
        this.context = new EditorPartOpacityContext(
                resolver,
                modelGuard,
                structureAccess,
                morphTargetAccess,
                hierarchyEditAccess,
                authoringWriter,
                bindingReads);
        this.readSupport = new EditorPartOpacityReadSupport(context);
        this.writeOps = new EditorPartOpacityWriteOps(context, readSupport);
        this.keyframeSync = new EditorPartOpacityKeyframeSync(context, readSupport, writeOps);
    }

    /**
     * Binds the session lifecycle event publisher for direct model-object structural writes.
     *
     * @param events model-object lifecycle event publisher
     */
    public void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        context.bindModelObjectLifecycleEvents(events);
    }

    /**
     * Performs parts on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @return parts result
     */
    public Parts parts(final String identity, final Object source, final Object model) {
        context.requireProjectionAuthorization();
        context.modelGuard().requireCurrent(identity, model);
        return keyframeSync.createParts(identity, source, model);
    }

    /**
     * Updates the identifier of a part on the active editor model.
     *
     * @param identity model identity
     * @param source host model source
     * @param model host live model
     * @param id current part identifier
     * @param expectedSource expected host part source
     * @param expectedPart expected live host part
     * @param requestedId new part identifier string
     */
    public void setPartId(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedId) {
        writeOps.setPartId(identity, source, model, id, expectedSource, expectedPart, requestedId);
    }

    /**
     * Updates the clipping mask ArtMesh identifiers for a part.
     *
     * @param identity model identity
     * @param source host model source
     * @param model host live model
     * @param id current part identifier
     * @param expectedSource expected host part source
     * @param expectedPart expected live host part
     * @param masks clipping mask ArtMesh identifiers
     */
    public void setPartMaskIds(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final List<ArtMeshId> masks) {
        writeOps.setPartMaskIds(identity, source, model, id, expectedSource, expectedPart, masks);
    }

    /**
     * Updates the alpha composition mode for a part.
     *
     * @param identity model identity
     * @param source host model source
     * @param model host live model
     * @param id current part identifier
     * @param expectedSource expected host part source
     * @param expectedPart expected live host part
     * @param composition alpha composition mode
     */
    public void setPartAlphaComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final AlphaComposition composition) {
        writeOps.setPartAlphaComposition(identity, source, model, id, expectedSource, expectedPart, composition);
    }

    /**
     * Reads the clipping mask ArtMesh identifiers for a bound part.
     *
     * @param identity model identity
     * @param source host model source
     * @param model host live model
     * @param binding bound part tuple
     * @return clipping mask ArtMesh identifiers
     */
    public List<ArtMeshId> maskIds(
            final String identity, final Object source, final Object model, final PartBinding binding) {
        return readSupport.maskIds(identity, source, model, binding);
    }

    /**
     * Reads the alpha composition mode for a bound part.
     *
     * @param binding bound part tuple
     * @return alpha composition mode
     */
    public AlphaComposition alphaComposition(final PartBinding binding) {
        return readSupport.alphaComposition(binding);
    }
}
