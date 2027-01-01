package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacitySelectorContract;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import java.util.EnumSet;
import java.util.Objects;
import java.util.function.BooleanSupplier;

/** Exact, generation-bound Editor authoring projection for Part opacity. */
public final class EditorPartOpacityAccess extends EditorPartOpacityReadSupport {

    static final String BASIC_SETTING_OPERATION_ID = "cubism.part.basic-setting-write";
    static final String INSPECTOR_OPERATION_ID = "cubism.part.inspector-write";
    static final String OPACITY_OPERATION_ID = "cubism.part.set-opacity";

    /**
     * Binds the session lifecycle event publisher for direct model-object structural writes.
     *
     * @param events model-object lifecycle event publisher
     */
    public void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = events;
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
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.structureAccess = Objects.requireNonNull(structureAccess, "structureAccess");
        this.morphTargetAccess = Objects.requireNonNull(morphTargetAccess, "morphTargetAccess");
        this.hierarchyEditAccess = Objects.requireNonNull(hierarchyEditAccess, "hierarchyEditAccess");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.bindingReads = bindingReads;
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
        requireProjectionAuthorization();
        modelGuard.requireCurrent(identity, model);
        return new EditorParts(identity, source, model);
    }

    @Override
    boolean opacityAuthorized() {
        if (authoringOpacityGeneration()) {
            return opacityWriteAuthorized();
        }
        return resolver.authorizesFeature(
                EditorPartOpacityReadSelectorContract.ADAPTER_SLICE_ID,
                EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                EditorPartOpacityReadSelectorContract.REQUIRED_ALIASES);
    }

    @Override
    boolean opacityWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID,
                EditorPartOpacitySelectorContract.CAPABILITY_ID,
                EditorPartOpacitySelectorContract.REQUIRED_ALIASES);
    }

    /**
     * Returns whether this host's verified record declares a capability at all.
     *
     * <p>Generation-keyed contract selection reads the record instead of the admitted version
     * string, so a successor reviewed generation keeps its own contract rather than falling back
     * to the reduced one an earlier generation needed.</p>
     *
     * @param adapterSliceId the adapter slice that owns the capability
     * @param capabilityId the capability whose presence decides the generation
     * @return {@code true} when the verified record lists the capability
     */
    @Override
    boolean recordDeclaresCapability(final String adapterSliceId, final String capabilityId) {
        return resolver.authorizesFeature(adapterSliceId, capabilityId, java.util.Set.of());
    }

    /**
     * Returns whether this host's verified record carries the authoring-opacity generation.
     *
     * <p>The authoring generation adds {@code cubism.editor-model.part-opacity.write} and reads
     * the value from the current keyform; the earlier generation exposes only the evaluation
     * {@code parts-opacity} member. The generation is read from the record so a successor
     * reviewed generation is not mistaken for the earlier one.</p>
     *
     * @return {@code true} when the verified record declares the authoring-opacity capability
     */
    @Override
    boolean authoringOpacityGeneration() {
        return recordDeclaresCapability(
                EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID, EditorPartOpacitySelectorContract.CAPABILITY_ID);
    }

    /**
     * Returns whether this host's verified record carries a Part Inspector member.
     *
     * <p>Part alpha composition and clipping-mask ids arrived with the newer Inspector family;
     * earlier records carry only the id entry. Member presence is read from the record instead
     * of the admitted version string.</p>
     *
     * @param alias the Part Inspector selector alias whose presence decides the generation
     * @return {@code true} when the verified record carries the alias under the Inspector family
     */
    @Override
    boolean partInspectorCarries(final String alias) {
        return resolver.authorizesFeature(
                EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                java.util.Set.of(alias));
    }

    @Override
    boolean partExtendedReadCarries(final String alias) {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                java.util.Set.of(alias));
    }

    @Override
    boolean partExtendedWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_EXTENDED_ALIASES);
    }

    @Override
    EditorPartKeyformAccess.Writer partKeyformWriter(
            final Object modelSource, final java.util.function.Supplier<PartBinding> currentSupplier) {
        return (label, mutation, applied, compensation, restored) -> {
            final PartBinding current = currentSupplier.get();
            final Object app = EditorPartOpacityKeyframeSync.withPartCallSites(
                    resolver, sites -> sites.appControllerInstance().invokeStatic());
            authoringWriter.apply(EditorAuthoringWrite.of("cubism.part.keyform-write", label)
                    .subject("part:" + current.id().value() + ":keyform")
                    .refusalLabel(label)
                    .admit((edit, transactionLabel) -> {
                        final Object handler = EditorPartOpacityKeyframeSync.withPartCallSites(
                                resolver,
                                sites -> sites.parameterControllableSourceHandler()
                                        .invoke(current.source()));
                        final Object undo = EditorPartOpacityKeyframeSync.withPartCallSites(
                                resolver,
                                sites -> sites.parameterControllableHandlerCreateUndoForAllEdit()
                                        .invoke(handler, transactionLabel));
                        EditorAuthoringWrite.requireUndoAccepted(
                                EditorPartOpacityKeyframeSync.withPartCallSites(
                                        resolver, sites -> sites.undoAdd().invoke(edit, undo, Boolean.TRUE)),
                                "Part keyform authoring");
                        final Object listener =
                                resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                    EditorPartOpacityKeyframeSync.withPartCallSites(
                                            resolver,
                                            sites -> sites.modelSourceUpdateInstances()
                                                    .invoke(modelSource));
                                    refresh(app);
                                    return null;
                                });
                        EditorPartOpacityKeyframeSync.withPartCallSites(
                                resolver, sites -> sites.undoAddListener().invoke(undo, listener));
                    })
                    .mutate(() -> {
                        mutation.run();
                        EditorPartOpacityKeyframeSync.withPartCallSites(
                                resolver,
                                sites -> sites.modelSourceUpdateInstances().invoke(modelSource));
                    })
                    .verifyApplied(applied)
                    .compensate(() -> {
                        compensation.run();
                        EditorPartOpacityKeyframeSync.withPartCallSites(
                                resolver,
                                sites -> sites.modelSourceUpdateInstances().invoke(modelSource));
                    })
                    .restored(restored)
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.PART_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build());
        };
    }

    @Override
    void writePartSource(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism Part basic-setting write");
        final Object app = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.appControllerInstance().invokeStatic());
        authoringWriter.apply(EditorAuthoringWrite.of(BASIC_SETTING_OPERATION_ID, actionName)
                .subject("part:" + Integer.toHexString(System.identityHashCode(current.source())) + ":" + actionName)
                .refusalLabel(actionName)
                .admit((edit, transactionLabel) -> {
                    final Object partUndo = EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver,
                            sites ->
                                    sites.partSourceCreateUndoForBasicSettings().invoke(current.source(), actionName));
                    EditorAuthoringWrite.requireUndoAccepted(
                            EditorPartOpacityKeyframeSync.withPartCallSites(
                                    resolver, sites -> sites.undoAdd().invoke(edit, partUndo, Boolean.TRUE)),
                            "Part authoring");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                EditorPartOpacityKeyframeSync.withPartCallSites(
                                        resolver,
                                        sites -> sites.modelSourceUpdateVisibleLockHierarchy()
                                                .invoke(source));
                                EditorPartOpacityKeyframeSync.withPartCallSites(
                                        resolver,
                                        sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                refresh(app);
                                return null;
                            });
                    EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.undoAddListener().invoke(partUndo, listener));
                })
                .mutate(() -> {
                    mutation.run();
                    EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver,
                            sites -> sites.modelSourceUpdateVisibleLockHierarchy()
                                    .invoke(source));
                })
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    @Override
    void writePartInspector(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism Part inspector write");
        final Object app = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.appControllerInstance().invokeStatic());
        authoringWriter.apply(EditorAuthoringWrite.of(INSPECTOR_OPERATION_ID, actionName)
                .subject("part:" + Integer.toHexString(System.identityHashCode(current.source())) + ":" + actionName)
                .refusalLabel(actionName)
                .admit((edit, transactionLabel) -> {
                    final Object handler = EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.partSourceHandler().invoke(current.source()));
                    if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.partHandlerClass().isInstance(handler))) {
                        throw unavailable("Editor Part Undo handler is unavailable.");
                    }
                    final Object partUndo = EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver,
                            sites -> sites.partHandlerCreateUndoForAllEdit().invoke(handler, actionName));
                    EditorAuthoringWrite.requireUndoAccepted(
                            EditorPartOpacityKeyframeSync.withPartCallSites(
                                    resolver, sites -> sites.undoAdd().invoke(edit, partUndo, Boolean.TRUE)),
                            "Part Inspector");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                EditorPartOpacityKeyframeSync.withPartCallSites(
                                        resolver,
                                        sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                refreshBoth(app);
                                return null;
                            });
                    EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.undoAddListener().invoke(partUndo, listener));
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.DEFORMER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    @Override
    void setOpacityOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final float opacity) {
        EditorHostThread.requireHostThread("Cubism Part opacity write");
        if (!Float.isFinite(opacity)) {
            throw new IllegalArgumentException("opacity must be finite");
        }
        requireOpacityWriteAuthorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (Float.compare(opacity(current.part()), opacity) == 0) {
            return;
        }
        final float beforeOpacity = opacity(current.part());
        final Object app = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.appControllerInstance().invokeStatic());
        authoringWriter.apply(EditorAuthoringWrite.of(OPACITY_OPERATION_ID, ACTION_NAME)
                .subject(identity + ":part:" + id.value() + ":opacity")
                .refusalLabel("Part.setOpacity")
                .admit((edit, transactionLabel) -> {
                    final Object handler = EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.partSourceHandler().invoke(current.source()));
                    if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.partHandlerClass().isInstance(handler))) {
                        throw unavailable("Editor Part Undo handler is unavailable.");
                    }
                    final Object partUndo = EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver,
                            sites -> sites.partHandlerCreateUndoForAllEdit().invoke(handler, ACTION_NAME));
                    EditorAuthoringWrite.requireUndoAccepted(
                            EditorPartOpacityKeyframeSync.withPartCallSites(
                                    resolver, sites -> sites.undoAdd().invoke(edit, partUndo, Boolean.TRUE)),
                            "Part opacity");
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                EditorPartOpacityKeyframeSync.withPartCallSites(
                                        resolver,
                                        sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                refresh(app);
                                return null;
                            });
                    EditorPartOpacityKeyframeSync.withPartCallSites(
                            resolver, sites -> sites.undoAddListener().invoke(partUndo, listener));
                })
                .mutate(() -> EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver,
                        sites ->
                                sites.partFormSetOpacity().invoke(currentForm(current.part()), Float.valueOf(opacity))))
                .verifyApplied(() -> Float.compare(opacity(current.part()), opacity) == 0)
                .compensate(() -> EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver,
                        sites -> sites.partFormSetOpacity()
                                .invoke(currentForm(current.part()), Float.valueOf(beforeOpacity))))
                .restored(() -> Float.compare(opacity(current.part()), beforeOpacity) == 0)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    @Override
    BlendMode partBlendMode(final PartBinding binding) {
        return EditorCompositionCodec.toBlendMode(partColorComposition(binding));
    }

    @Override
    ColorComposition partColorComposition(final PartBinding binding) {
        if (!resolver.hasAlias("cubism.editor-model.part-source.color-composition")) {
            throw new UnsupportedOperationException(
                    "Part color composition requires Cubism 5.3+ verified host evidence.");
        }
        final Object raw = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceColorComposition().invoke(binding.source()));
        if (!(raw instanceof Enum<?>)) {
            throw EditorPartOpacityReadSupport.unavailable("Editor Part color composition is invalid.");
        }
        return EditorCompositionCodec.decodeColorComposition(raw);
    }

    @Override
    void setPartColorComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final ColorComposition composition) {
        EditorHostThread.dispatch("Cubism Part color-composition write", () -> {
            setPartColorCompositionOnEdt(identity, source, model, id, expectedSource, expectedPart, composition);
            return null;
        });
    }

    void setPartColorCompositionOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final ColorComposition composition) {
        final ColorComposition requested = EditorCompositionCodec.requireWritableColorComposition(composition);
        if (!resolver.hasAlias("cubism.editor-model.part-source.color-composition")
                || !resolver.hasAlias("cubism.editor-model.part-source.set-color-composition")
                || !resolver.hasAlias("cubism.editor-model.color-composition.values")) {
            throw new UnsupportedOperationException(
                    "Part color composition editing requires Cubism 5.3+ verified host evidence.");
        }
        requirePartInspector5302Authorization();
        final PartBinding current = requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object hostMode = resolveHostColorComposition(requested);
        if (hostMode.equals(EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceColorComposition().invoke(current.source())))) {
            return;
        }
        writePartInspector(
                source,
                current,
                COLOR_COMPOSITION_ACTION_NAME,
                () -> EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver, sites -> sites.partSourceSetColorComposition().invoke(current.source(), hostMode)),
                () -> hostMode.equals(EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver, sites -> sites.partSourceColorComposition().invoke(current.source()))));
        requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    Object resolveHostColorComposition(final ColorComposition composition) {
        final Object rawValues = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.colorCompositionValues().invokeStatic());
        if (!(rawValues instanceof Object[] values)) {
            throw EditorPartOpacityReadSupport.unavailable("Editor color composition enum values are unavailable.");
        }
        final String targetName = composition.name();
        for (Object value : values) {
            if (value instanceof Enum<?> constant && targetName.equals(constant.name())) {
                return value;
            }
        }
        throw EditorPartOpacityReadSupport.unavailable("Editor color composition enum value is absent: " + targetName);
    }
}
