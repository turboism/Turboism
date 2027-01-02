package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.composition.EditorCompositionCodec;
import dev.turboism.adapter.cubism.editor.part.EditorPartOpacityAccess.PartBinding;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Transaction and write-dispatch collaborator for {@link EditorPartOpacityAccess}. */
final class EditorPartOpacityWriteOps {

    private static final String BASIC_SETTING_OPERATION_ID = "cubism.part.basic-setting-write";
    private static final String INSPECTOR_OPERATION_ID = "cubism.part.inspector-write";
    private static final String OPACITY_OPERATION_ID = "cubism.part.set-opacity";

    private final EditorPartOpacityContext context;
    private final EditorPartOpacityReadSupport readSupport;

    EditorPartOpacityWriteOps(final EditorPartOpacityContext context, final EditorPartOpacityReadSupport readSupport) {
        this.context = Objects.requireNonNull(context, "context");
        this.readSupport = Objects.requireNonNull(readSupport, "readSupport");
    }

    EditorPartKeyformAccess.Writer partKeyformWriter(
            final Object modelSource, final Supplier<PartBinding> currentSupplier) {
        return (label, mutation, applied, compensation, restored) -> {
            final PartBinding current = currentSupplier.get();
            final Object app =
                    context.part(sites -> sites.appControllerInstance().invokeStatic());
            context.authoringWriter()
                    .apply(EditorAuthoringWrite.of("cubism.part.keyform-write", label)
                            .subject("part:" + current.id().value() + ":keyform")
                            .refusalLabel(label)
                            .admit((edit, transactionLabel) -> {
                                final Object handler = context.part(sites -> sites.parameterControllableSourceHandler()
                                        .invoke(current.source()));
                                final Object undo =
                                        context.part(sites -> sites.parameterControllableHandlerCreateUndoForAllEdit()
                                                .invoke(handler, transactionLabel));
                                EditorAuthoringWrite.requireUndoAccepted(
                                        context.part(sites -> sites.undoAdd().invoke(edit, undo, Boolean.TRUE)),
                                        "Part keyform authoring");
                                final Object listener = context.resolver()
                                        .createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                            context.part(sites -> sites.modelSourceUpdateInstances()
                                                    .invoke(modelSource));
                                            context.refresh(app);
                                            return null;
                                        });
                                context.part(sites -> sites.undoAddListener().invoke(undo, listener));
                            })
                            .mutate(() -> {
                                mutation.run();
                                context.part(sites ->
                                        sites.modelSourceUpdateInstances().invoke(modelSource));
                            })
                            .verifyApplied(applied)
                            .compensate(() -> {
                                compensation.run();
                                context.part(sites ->
                                        sites.modelSourceUpdateInstances().invoke(modelSource));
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

    void writePartSource(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism Part basic-setting write");
        final Object app = context.part(sites -> sites.appControllerInstance().invokeStatic());
        context.authoringWriter()
                .apply(EditorAuthoringWrite.of(BASIC_SETTING_OPERATION_ID, actionName)
                        .subject("part:" + Integer.toHexString(System.identityHashCode(current.source())) + ":"
                                + actionName)
                        .refusalLabel(actionName)
                        .admit((edit, transactionLabel) -> {
                            final Object partUndo = context.part(sites ->
                                    sites.partSourceCreateUndoForBasicSettings().invoke(current.source(), actionName));
                            EditorAuthoringWrite.requireUndoAccepted(
                                    context.part(sites -> sites.undoAdd().invoke(edit, partUndo, Boolean.TRUE)),
                                    "Part authoring");
                            final Object listener = context.resolver()
                                    .createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                        context.part(sites -> sites.modelSourceUpdateVisibleLockHierarchy()
                                                .invoke(source));
                                        context.part(sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                        context.refresh(app);
                                        return null;
                                    });
                            context.part(sites -> sites.undoAddListener().invoke(partUndo, listener));
                        })
                        .mutate(() -> {
                            mutation.run();
                            context.part(sites -> sites.modelSourceUpdateVisibleLockHierarchy()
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

    void writePartInspector(
            final Object source,
            final PartBinding current,
            final String actionName,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism Part inspector write");
        final Object app = context.part(sites -> sites.appControllerInstance().invokeStatic());
        context.authoringWriter()
                .apply(EditorAuthoringWrite.of(INSPECTOR_OPERATION_ID, actionName)
                        .subject("part:" + Integer.toHexString(System.identityHashCode(current.source())) + ":"
                                + actionName)
                        .refusalLabel(actionName)
                        .admit((edit, transactionLabel) -> {
                            final Object handler = context.part(
                                    sites -> sites.partSourceHandler().invoke(current.source()));
                            if (!context.part(sites -> sites.partHandlerClass().isInstance(handler))) {
                                throw EditorPartOpacityContext.unavailable("Editor Part Undo handler is unavailable.");
                            }
                            final Object partUndo = context.part(sites ->
                                    sites.partHandlerCreateUndoForAllEdit().invoke(handler, actionName));
                            EditorAuthoringWrite.requireUndoAccepted(
                                    context.part(sites -> sites.undoAdd().invoke(edit, partUndo, Boolean.TRUE)),
                                    "Part Inspector");
                            final Object listener = context.resolver()
                                    .createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                        context.part(sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                        context.refreshBoth(app);
                                        return null;
                                    });
                            context.part(sites -> sites.undoAddListener().invoke(partUndo, listener));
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

    void setOpacity(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final float opacity) {
        EditorHostThread.dispatch("Cubism Part opacity write", () -> {
            setOpacityOnEdt(identity, source, model, id, expectedSource, expectedPart, opacity);
            return null;
        });
    }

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
        context.requireOpacityWriteAuthorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (Float.compare(readSupport.opacity(current.part()), opacity) == 0) {
            return;
        }
        final float beforeOpacity = readSupport.opacity(current.part());
        final Object app = context.part(sites -> sites.appControllerInstance().invokeStatic());
        context.authoringWriter()
                .apply(EditorAuthoringWrite.of(OPACITY_OPERATION_ID, EditorPartOpacityContext.ACTION_NAME)
                        .subject(identity + ":part:" + id.value() + ":opacity")
                        .refusalLabel("Part.setOpacity")
                        .admit((edit, transactionLabel) -> {
                            final Object handler = context.part(
                                    sites -> sites.partSourceHandler().invoke(current.source()));
                            if (!context.part(sites -> sites.partHandlerClass().isInstance(handler))) {
                                throw EditorPartOpacityContext.unavailable("Editor Part Undo handler is unavailable.");
                            }
                            final Object partUndo = context.part(sites -> sites.partHandlerCreateUndoForAllEdit()
                                    .invoke(handler, EditorPartOpacityContext.ACTION_NAME));
                            EditorAuthoringWrite.requireUndoAccepted(
                                    context.part(sites -> sites.undoAdd().invoke(edit, partUndo, Boolean.TRUE)),
                                    "Part opacity");
                            final Object listener = context.resolver()
                                    .createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                        context.part(sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                        context.refresh(app);
                                        return null;
                                    });
                            context.part(sites -> sites.undoAddListener().invoke(partUndo, listener));
                        })
                        .mutate(() -> context.part(sites -> sites.partFormSetOpacity()
                                .invoke(readSupport.currentForm(current.part()), Float.valueOf(opacity))))
                        .verifyApplied(() -> Float.compare(readSupport.opacity(current.part()), opacity) == 0)
                        .compensate(() -> context.part(sites -> sites.partFormSetOpacity()
                                .invoke(readSupport.currentForm(current.part()), Float.valueOf(beforeOpacity))))
                        .restored(() -> Float.compare(readSupport.opacity(current.part()), beforeOpacity) == 0)
                        .refresh(EnumSet.of(
                                EditorRefreshRequirement.MODEL_INSTANCES,
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY))
                        .build());
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void setName(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedName) {
        EditorHostThread.dispatch("Cubism Part name write", () -> {
            setNameOnEdt(identity, source, model, id, expectedSource, expectedPart, requestedName);
            return null;
        });
    }

    void setNameOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedName) {
        final String name = Objects.requireNonNull(requestedName, "name");
        if (name.isBlank()) {
            throw new IllegalArgumentException("name must not be blank");
        }
        context.requireNameWriteAuthorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (name.equals(readSupport.name(current))) {
            return;
        }
        writePartSource(
                source,
                current,
                EditorPartOpacityContext.NAME_ACTION_NAME,
                () -> context.part(sites -> sites.partSourceSetLocalName().invoke(current.source(), name)),
                () -> name.equals(readSupport.name(current)));
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void setPartId(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedId) {
        EditorHostThread.dispatch("Cubism Part ID write", () -> {
            setPartIdOnEdt(identity, source, model, id, expectedSource, expectedPart, requestedId);
            return null;
        });
    }

    void setPartIdOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String requestedId) {
        final String newId = Objects.requireNonNull(requestedId, "id");
        context.requirePartInspectorAuthorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (newId.equals(id.value())) {
            return;
        }
        if (newId.isEmpty()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (!EditorPartOpacityContext.isValidCubismId(newId)) {
            throw new IllegalArgumentException("id violates Cubism ID rules: " + newId);
        }
        if (readSupport.duplicateObjectId(identity, source, model, newId)) {
            throw new IllegalArgumentException("Cubism object ID is already present: " + newId);
        }
        writePartInspector(
                source,
                current,
                EditorPartOpacityContext.ID_ACTION_NAME,
                () -> {
                    final Object hostId =
                            context.part(sites -> sites.partIdCreate().construct(newId));
                    context.part(sites -> sites.partSourceSetId().invoke(current.source(), hostId));
                    context.verifyModel(source);
                },
                () -> {
                    final Object actualId =
                            context.part(sites -> sites.partSourceId().invoke(current.source()));
                    return actualId != null
                            && newId.equals(
                                    context.part(sites -> sites.idValue().invoke(actualId)));
                });
    }

    void setPartMaskIds(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final List<ArtMeshId> masks) {
        EditorHostThread.dispatch("Cubism Part clipping-mask write", () -> {
            setPartMaskIdsOnEdt(identity, source, model, id, expectedSource, expectedPart, masks);
            return null;
        });
    }

    void setPartMaskIdsOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final List<ArtMeshId> masks) {
        final List<ArtMeshId> requested = List.copyOf(Objects.requireNonNull(masks, "masks"));
        context.requirePartInspector5302Authorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final List<Object> hostGuids = readSupport.resolveArtMeshGuids(identity, source, model, requested);
        writePartInspector(
                source,
                current,
                EditorPartOpacityContext.MASK_ACTION_NAME,
                () -> {
                    final Object clipList =
                            context.part(sites -> sites.partSourceClipGuidList().invoke(current.source()));
                    if (!(clipList instanceof List<?>)) {
                        throw EditorPartOpacityContext.unavailable("Editor Part clip-guid list is unavailable.");
                    }
                    // Verified host clipping GUID list is mutated as List<Object>.
                    @SuppressWarnings("unchecked")
                    final List<Object> list = (List<Object>) clipList;
                    list.clear();
                    list.addAll(hostGuids);
                },
                () -> {
                    final Object clipList =
                            context.part(sites -> sites.partSourceClipGuidList().invoke(current.source()));
                    return clipList instanceof List<?> actual && actual.equals(hostGuids);
                });
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void setPartAlphaComposition(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final AlphaComposition composition) {
        EditorHostThread.dispatch("Cubism Part alpha-composition write", () -> {
            setPartAlphaCompositionOnEdt(identity, source, model, id, expectedSource, expectedPart, composition);
            return null;
        });
    }

    void setPartAlphaCompositionOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final AlphaComposition composition) {
        Objects.requireNonNull(composition, "composition");
        if (composition == AlphaComposition.UNKNOWN) {
            throw new IllegalArgumentException("alpha composition must be a concrete mode");
        }
        if (!context.partInspectorCarries("cubism.editor-model.part-source.alpha-composition")) {
            throw new UnsupportedOperationException(
                    "Part alpha composition is unavailable on this Cubism host (its verified record carries no"
                            + " Part alpha-composition member).");
        }
        context.requirePartInspector5302Authorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object host = context.part(sites -> EditorPartCallSiteRouting.alphaCompositionField(sites, composition)
                .readStatic());
        final Object currentHost =
                context.part(sites -> sites.partSourceAlphaComposition().invoke(current.source()));
        if (currentHost == host) {
            return;
        }
        writePartInspector(
                source,
                current,
                EditorPartOpacityContext.ALPHA_ACTION_NAME,
                () -> context.part(
                        sites -> sites.partSourceSetAlphaComposition().invoke(current.source(), host)),
                () -> context.part(sites -> sites.partSourceAlphaComposition().invoke(current.source())) == host);
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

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
        if (!context.resolver().hasAlias("cubism.editor-model.part-source.color-composition")
                || !context.resolver().hasAlias("cubism.editor-model.part-source.set-color-composition")
                || !context.resolver().hasAlias("cubism.editor-model.color-composition.values")) {
            throw new UnsupportedOperationException(
                    "Part color composition editing requires Cubism 5.3+ verified host evidence.");
        }
        context.requirePartInspector5302Authorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object hostMode = resolveHostColorComposition(requested);
        if (hostMode.equals(
                context.part(sites -> sites.partSourceColorComposition().invoke(current.source())))) {
            return;
        }
        writePartInspector(
                source,
                current,
                EditorPartOpacityContext.COLOR_COMPOSITION_ACTION_NAME,
                () -> context.part(
                        sites -> sites.partSourceSetColorComposition().invoke(current.source(), hostMode)),
                () -> hostMode.equals(
                        context.part(sites -> sites.partSourceColorComposition().invoke(current.source()))));
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    Object resolveHostColorComposition(final ColorComposition composition) {
        final Object rawValues =
                context.part(sites -> sites.colorCompositionValues().invokeStatic());
        if (!(rawValues instanceof Object[] values)) {
            throw EditorPartOpacityContext.unavailable("Editor color composition enum values are unavailable.");
        }
        final String targetName = composition.name();
        for (Object value : values) {
            if (value instanceof Enum<?> constant && targetName.equals(constant.name())) {
                return value;
            }
        }
        throw EditorPartOpacityContext.unavailable("Editor color composition enum value is absent: " + targetName);
    }

    void setExtendedPartBoolean(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String readAlias,
            final String writeAlias,
            final String actionName,
            final String featureLabel,
            final boolean value) {
        EditorHostThread.dispatch("Cubism " + featureLabel + " write", () -> {
            setExtendedPartBooleanOnEdt(
                    identity,
                    source,
                    model,
                    id,
                    expectedSource,
                    expectedPart,
                    readAlias,
                    writeAlias,
                    actionName,
                    featureLabel,
                    value);
            return null;
        });
    }

    void setExtendedPartBooleanOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final String readAlias,
            final String writeAlias,
            final String actionName,
            final String featureLabel,
            final boolean value) {
        if (!context.partExtendedWriteAuthorized() || !context.partExtendedReadCarries(readAlias)) {
            throw new UnsupportedOperationException(featureLabel
                    + " editing is unavailable on this Cubism host without verified Cubism 5.3+ Part compositing"
                    + " selectors.");
        }
        context.requirePartInspector5302Authorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        if (readSupport.extendedPartBoolean(current, readAlias, featureLabel) == value) {
            return;
        }
        writePartInspector(
                source,
                current,
                actionName,
                () -> context.part(sites -> EditorPartCallSiteRouting.extendedPartWriteCallSite(sites, writeAlias)
                        .invoke(current.source(), Boolean.valueOf(value))),
                () -> readSupport.extendedPartBoolean(current, readAlias, featureLabel) == value);
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }

    void setPartFormColor(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final Color color,
            final boolean multiply) {
        EditorHostThread.dispatch(
                multiply ? "Cubism Part multiply-color write" : "Cubism Part screen-color write", () -> {
                    setPartFormColorOnEdt(identity, source, model, id, expectedSource, expectedPart, color, multiply);
                    return null;
                });
    }

    void setPartFormColorOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final PartId id,
            final Object expectedSource,
            final Object expectedPart,
            final Color color,
            final boolean multiply) {
        final Color requested = Objects.requireNonNull(color, "color");
        EditorPartOpacityContext.requireColorChannels(requested);
        final String formColorAlias = multiply
                ? "cubism.editor-model.part-form.multiply-color"
                : "cubism.editor-model.part-form.screen-color";
        final String featureLabel = multiply ? "Part multiply color" : "Part screen color";
        if (!context.partExtendedReadCarries(formColorAlias)
                || !context.partExtendedReadCarries("cubism.editor-model.part-form.class")
                || !context.partFloatColorWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    featureLabel + " editing is unavailable on this Cubism host without verified selectors.");
        }
        context.requirePartInspector5302Authorization();
        final PartBinding current =
                readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
        final Object hostColor =
                context.part(sites -> (multiply ? sites.partFormMultiplyColor() : sites.partFormScreenColor())
                        .invoke(readSupport.currentForm(current.part())));
        if (hostColor == null) {
            throw EditorPartOpacityContext.unavailable("Editor " + featureLabel + " is unavailable.");
        }
        if (readSupport.sameFloatColor(hostColor, requested)) {
            return;
        }
        writePartInspector(
                source,
                current,
                multiply
                        ? EditorPartOpacityContext.MULTIPLY_COLOR_ACTION_NAME
                        : EditorPartOpacityContext.SCREEN_COLOR_ACTION_NAME,
                () -> {
                    context.part(sites -> sites.floatColorSetRed().invoke(hostColor, Float.valueOf(requested.red())));
                    context.part(
                            sites -> sites.floatColorSetGreen().invoke(hostColor, Float.valueOf(requested.green())));
                    context.part(sites -> sites.floatColorSetBlue().invoke(hostColor, Float.valueOf(requested.blue())));
                    context.part(
                            sites -> sites.floatColorSetAlpha().invoke(hostColor, Float.valueOf(requested.alpha())));
                },
                () -> readSupport.sameFloatColor(hostColor, requested));
        readSupport.requireCurrentPart(identity, source, model, id, expectedSource, expectedPart);
    }
}
