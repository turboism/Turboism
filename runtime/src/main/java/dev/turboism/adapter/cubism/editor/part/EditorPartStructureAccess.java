package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorPartStructureSelectorContract;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.EnumSet;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Exact, generation-bound Editor projection for Part collection structure writes (add / copy / delete). */
public final class EditorPartStructureAccess {

    private static final String OPERATION_ID = "cubism.part.structure-edit";

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;

    /**
     * Creates a new editor part structure access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringWriter authoring writer
     */
    public EditorPartStructureAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    /**
     * Performs add on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     * @param parentId parent id
     * @return add result
     */
    public PartId add(
            final String identity, final Object source, final Object model, final PartId id, final PartId parentId) {
        return EditorHostThread.dispatch(
                "Cubism Part structure", () -> addOnHostThread(identity, source, model, id, parentId));
    }

    private PartId addOnHostThread(
            final String identity, final Object source, final Object model, final PartId id, final PartId parentId) {
        if (parentId == null) {
            requireRootCreateAuthorization();
        } else {
            requireAuthorization();
        }
        Objects.requireNonNull(id, "id");
        if (!InspectorIdRules.isValidCubismId(id.value())) {
            throw new IllegalArgumentException("id violates Cubism ID rules: " + id.value());
        }
        modelGuard.requireCurrent(identity, model);
        if (findSource(source, model, id) != null) {
            throw new IllegalArgumentException("Cubism part ID is already present: " + id.value());
        }
        final Object parent = parentId == null ? rootPart(source) : requireSource(source, model, parentId);
        final Object hostId = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partIdCreate().construct(id.value()));
        final Object hostGuid = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partGuidCreate().construct());
        final Object hostSource = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceCreate().construct(source));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceSetLocalName().invoke(hostSource, id.value()));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceSetId().invoke(hostSource, hostId));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceSetGuid().invoke(hostSource, hostGuid));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceSetDefaultOrder().invoke(hostSource, Integer.valueOf(500)));
        final int index = childCount(parent);
        write(
                identity,
                source,
                model,
                "Turboism: Create Part",
                () -> EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver,
                        sites -> sites.partHandlerAddPartChild()
                                .invoke(parentHandler(parent), hostSource, Integer.valueOf(index))),
                () -> findSource(source, model, id) != null && children(parent).contains(hostSource));
        modelGuard.requireCurrent(identity, model);
        return id;
    }

    /**
     * Performs copy on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     * @return copy result
     */
    public PartId copy(final String identity, final Object source, final Object model, final PartId id) {
        return EditorHostThread.dispatch("Cubism Part structure", () -> copyOnHostThread(identity, source, model, id));
    }

    private PartId copyOnHostThread(final String identity, final Object source, final Object model, final PartId id) {
        requireAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object current = requireSource(source, model, id);
        final Object parent = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceParent().invoke(current));
        if (parent == null) {
            throw new IllegalStateException("Editor part source has no parent.");
        }
        final Object copied = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.copyHelperCopy().invokeStatic(current, null, Integer.valueOf(1), null));
        if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceClass().isInstance(copied))) {
            throw new IllegalStateException("Editor part copy is invalid.");
        }
        final Object freshId = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver,
                sites -> sites.modelHandlerCreateFreeIdDefault()
                        .invokeStatic(
                                modelHandler(source),
                                sites.partSourceId().invoke(copied),
                                null,
                                Integer.valueOf(2),
                                null));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceSetId().invoke(copied, freshId));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver,
                sites -> sites.partSourceSetGuid()
                        .invoke(copied, sites.partGuidCreate().construct()));
        final int index = childIndex(parent, current) + 1;
        final PartId copiedId = new PartId(text(EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.idValue().invoke(freshId))));
        write(
                identity,
                source,
                model,
                "Turboism: Duplicate Part",
                () -> EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver,
                        sites -> sites.partHandlerAddPartChild()
                                .invoke(parentHandler(parent), copied, Integer.valueOf(index))),
                () -> findSource(source, model, copiedId) != null
                        && children(parent).contains(copied));
        modelGuard.requireCurrent(identity, model);
        return copiedId;
    }

    /**
     * Performs remove on the active editor adapter.
     *
     * @param identity identity
     * @param source source
     * @param model model
     * @param id id
     */
    public void remove(final String identity, final Object source, final Object model, final PartId id) {
        EditorHostThread.dispatch("Cubism Part structure", () -> {
            removeOnHostThread(identity, source, model, id);
            return null;
        });
    }

    private void removeOnHostThread(final String identity, final Object source, final Object model, final PartId id) {
        requireAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object current = requireSource(source, model, id);
        final Object modelInstance = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.modelSourceCurrentInstance().invoke(source));
        write(
                identity,
                source,
                model,
                "Turboism: Delete Part",
                () -> EditorPartOpacityKeyframeSync.withPartCallSites(
                        resolver,
                        sites -> sites.modelHandlerRemoveObjects()
                                .invoke(modelHandler(source), List.of(current), modelInstance, Boolean.FALSE)),
                () -> findSource(source, model, id) == null);
        modelGuard.requireCurrent(identity, model);
    }

    private void requireAuthorization() {
        requireAuthorization(
                EditorPartStructureSelectorContract.REQUIRED_ALIASES,
                "Part structure editing is unavailable without exact verified host evidence.");
    }

    private void requireRootCreateAuthorization() {
        requireAuthorization(
                EditorPartStructureSelectorContract.ROOT_CREATE_REQUIRED_ALIASES,
                "Root Part creation is unavailable without exact verified host evidence.");
    }

    private void requireAuthorization(final java.util.Set<String> aliases, final String message) {
        if (!resolver.authorizesFeature(
                EditorPartStructureSelectorContract.ADAPTER_SLICE_ID,
                EditorPartStructureSelectorContract.CAPABILITY_ID,
                aliases)) {
            throw new UnsupportedOperationException(message);
        }
    }

    private Object modelHandler(final Object source) {
        final Object handler = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.modelSourceHandler().invoke(source));
        if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.modelHandlerClass().isInstance(handler))) {
            throw new IllegalStateException("Editor model handler is unavailable.");
        }
        return handler;
    }

    private Object rootPart(final Object source) {
        final Object root = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.modelSourceRootPart().invoke(source));
        if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceClass().isInstance(root))) {
            throw new IllegalStateException("Editor root part is unavailable.");
        }
        return root;
    }

    private Object parentHandler(final Object partSource) {
        final Object handler = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceHandler().invoke(partSource));
        if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partHandlerClass().isInstance(handler))) {
            throw new IllegalStateException("Editor part handler is unavailable.");
        }
        return handler;
    }

    private int childCount(final Object partSource) {
        return children(partSource).size();
    }

    private int childIndex(final Object partSource, final Object child) {
        final int index = children(partSource).indexOf(child);
        if (index < 0) {
            throw new IllegalStateException("Editor part is absent from its declared parent.");
        }
        return index;
    }

    private List<?> children(final Object partSource) {
        final Object raw = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceChildren().invoke(partSource));
        if (!(raw instanceof List<?> children)) {
            throw new IllegalStateException("Editor part children are unavailable.");
        }
        return children;
    }

    private Object findSource(final Object source, final Object model, final PartId id) {
        final Object rawSources = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.modelSourceParts().invoke(source));
        if (!(rawSources instanceof List<?> partSources)) {
            throw new IllegalStateException("Editor part collection is unavailable.");
        }
        for (Object partSource : partSources) {
            if (!EditorPartOpacityKeyframeSync.withPartCallSites(
                    resolver, sites -> sites.partSourceClass().isInstance(partSource))) {
                throw new IllegalStateException("Editor part collection contains an invalid value.");
            }
            if (sourceId(partSource).equals(id)) return partSource;
        }
        return null;
    }

    private Object requireSource(final Object source, final Object model, final PartId id) {
        final Object partSource = findSource(source, model, id);
        if (partSource == null) {
            throw new NoSuchElementException("Cubism part is absent: " + id.value());
        }
        return partSource;
    }

    private PartId sourceId(final Object partSource) {
        final Object hostId = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.partSourceId().invoke(partSource));
        return new PartId(text(EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.idValue().invoke(hostId))));
    }

    private void write(
            final String identity,
            final Object source,
            final Object model,
            final String actionName,
            final Supplier<Object> undoSupplier,
            final BooleanSupplier verifyApplied) {
        requireHostThread(actionName);
        modelGuard.requireCurrent(identity, model);
        final Object app = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.appControllerInstance().invokeStatic());
        activeDocumentFor(source, app);
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, actionName)
                .subject(identity + ":part-structure:" + actionName)
                .refusalLabel(actionName)
                // The native add/copy/delete returns the Undo object that already performed the
                // write, so the mutation only re-checks the binding it was admitted against.
                .admit((edit, transactionLabel) -> {
                    final Object undo = undoSupplier.get();
                    EditorAuthoringWrite.requireUndoAccepted(
                            EditorPartOpacityKeyframeSync.withPartCallSites(
                                    resolver, sites -> sites.undoAdd().invoke(edit, undo, Boolean.TRUE)),
                            actionName);
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                EditorPartOpacityKeyframeSync.withPartCallSites(
                                        resolver,
                                        sites -> sites.modelSourceUpdateInstances()
                                                .invoke(source));
                                refresh(app);
                                return null;
                            });
                    requireListenerAccepted(
                            EditorPartOpacityKeyframeSync.withPartCallSites(
                                    resolver, sites -> sites.undoAddListener().invoke(undo, listener)),
                            actionName);
                })
                .mutate(() -> {
                    modelGuard.requireCurrent(identity, model);
                    activeDocumentFor(source, app);
                })
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private Object activeDocumentFor(final Object source, final Object app) {
        final Object document = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.appControllerCurrentDocument().invoke(app));
        final Object activeSource = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.modelingDocumentModelSource().invoke(document));
        if (activeSource != source) {
            throw new IllegalStateException(
                    "Cubism document reference is stale for the active Editor model generation.");
        }
        return document;
    }

    private static void requireListenerAccepted(final Object accepted, final String actionName) {
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the " + actionName + " Undo listener.");
        }
    }

    private static void requireHostThread(final String actionName) {
        EditorHostThread.requireHostThread("Cubism Part structure write: " + actionName);
    }

    private void refresh(final Object app) {
        final Object completePack = EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.appControllerCompletePack().invoke(app));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE));
        EditorPartOpacityKeyframeSync.withPartCallSites(
                resolver, sites -> sites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE));
    }

    private static String text(final Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw new IllegalStateException("Editor part structure text is unavailable.");
        }
        return text;
    }
}
