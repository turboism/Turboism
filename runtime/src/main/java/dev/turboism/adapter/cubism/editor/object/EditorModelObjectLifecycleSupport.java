package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.mesh.MeshEditLifecycleEvents;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.sdk.cubism.event.MeshEditLifecycleEvent;
import dev.turboism.sdk.cubism.event.ModelObjectLifecycleEvent;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.ModelObjectDeletePolicy;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Shared helper for emitting {@link ModelObjectLifecycleEvent} and
 * {@link MeshEditLifecycleEvent} phases at direct Editor write boundaries.
 *
 * <p>Every helper checks {@code isActiveOnCurrentThread()} first so calls originating from an
 * outer high-level service (such as {@code RuntimeModelObjectService} or
 * {@code RuntimeMeshEditService}) do not double-publish.</p>
 */
public final class EditorModelObjectLifecycleSupport {

    private EditorModelObjectLifecycleSupport() {}

    /**
     * Seam allowing Editor view handles to expose their immutable
     * {@link ModelObjectReference} without triggering {@code current()} staleness lookups
     * before the target write method performs its own validation.
     */
    public interface EditorLifecycleHandle extends dev.turboism.core.event.DeferredSemanticLifecycleScope.VetoGuarded {
        /**
         * Returns the immutable model-object reference for this handle.
         *
         * @return raw lifecycle reference
         */
        ModelObjectReference rawLifecycleReference();
    }

    /**
     * Extracts a parent reference from a {@link Part} handle without triggering staleness lookups.
     *
     * @param parent parent part handle, or {@code null}
     * @return optional parent reference
     */
    public static Optional<ModelObjectReference> parentRef(final Part parent) {
        if (parent == null) {
            return Optional.empty();
        }
        if (parent instanceof EditorLifecycleHandle handle) {
            return Optional.of(handle.rawLifecycleReference());
        }
        return Optional.of(
                new ModelObjectReference(ModelObjectKind.PART, parent.id().value()));
    }

    /**
     * Extracts a parent reference from a {@link Deformer} handle without triggering staleness lookups.
     *
     * @param parent parent deformer handle, or {@code null}
     * @return optional parent reference
     */
    public static Optional<ModelObjectReference> parentRef(final Deformer parent) {
        if (parent == null) {
            return Optional.empty();
        }
        if (parent instanceof EditorLifecycleHandle handle) {
            return Optional.of(handle.rawLifecycleReference());
        }
        return Optional.of(
                new ModelObjectReference(deformerKind(parent), parent.id().value()));
    }

    /**
     * Resolves a {@link ModelObjectReference} for an Editor object handle.
     *
     * @param handle editor object handle
     * @param kind fallback object kind
     * @param fallbackId fallback identifier supplier
     * @return resolved model-object reference
     */
    public static ModelObjectReference objectRef(
            final Object handle, final ModelObjectKind kind, final Supplier<String> fallbackId) {
        if (handle instanceof EditorLifecycleHandle editorHandle) {
            return editorHandle.rawLifecycleReference();
        }
        return new ModelObjectReference(kind, fallbackId.get());
    }

    private static final EnumSet<AutoDeformerSlot> ROTATION_AUTO_DEFORMER_SLOTS = EnumSet.of(
            AutoDeformerSlot.UPPER_BODY_Z,
            AutoDeformerSlot.RIGHT_ARM_ROT,
            AutoDeformerSlot.LEFT_ARM_ROT,
            AutoDeformerSlot.FACE_ROT,
            AutoDeformerSlot.RIGHT_EYE_BROWS_ROT,
            AutoDeformerSlot.LEFT_EYE_BROWS_ROT);

    /**
     * Single object creation request in a heterogeneous batch.
     *
     * @param kind model object kind
     * @param parent optional parent reference
     * @param requestedName optional requested object name
     */
    public record CreateRequest(
            ModelObjectKind kind, Optional<ModelObjectReference> parent, Optional<String> requestedName) {
        /**
         * Validates non-null components of a create request.
         *
         * @param kind model object kind
         * @param parent optional parent reference
         * @param requestedName optional requested object name
         */
        public CreateRequest {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(parent, "parent");
            Objects.requireNonNull(requestedName, "requestedName");
        }
    }

    /**
     * Single created object entry extracted from a heterogeneous batch result.
     *
     * @param kind model object kind
     * @param reference created object reference
     * @param summary optional summary name
     */
    public record CreatedObject(ModelObjectKind kind, ModelObjectReference reference, Optional<String> summary) {
        /**
         * Validates non-null components of a created object descriptor.
         *
         * @param kind model object kind
         * @param reference created object reference
         * @param summary optional summary name
         */
        public CreatedObject {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(summary, "summary");
        }
    }

    /**
     * Maps an {@link AutoDeformerSlot} to its corresponding {@link ModelObjectKind}.
     *
     * @param slot auto-deformer slot
     * @return corresponding model object kind
     */
    public static ModelObjectKind autoDeformerSlotKind(final AutoDeformerSlot slot) {
        Objects.requireNonNull(slot, "slot");
        return ROTATION_AUTO_DEFORMER_SLOTS.contains(slot)
                ? ModelObjectKind.ROTATION_DEFORMER
                : ModelObjectKind.WARP_DEFORMER;
    }

    /**
     * Resolves the {@link ModelObjectKind} for a {@link Deformer} handle.
     *
     * @param deformer deformer handle
     * @return rotation or warp deformer kind
     */
    public static ModelObjectKind deformerKind(final Deformer deformer) {
        return deformer instanceof RotationDeformer ? ModelObjectKind.ROTATION_DEFORMER : ModelObjectKind.WARP_DEFORMER;
    }

    /**
     * Trims a name string and returns it only when non-blank.
     *
     * @param name candidate name, or {@code null}
     * @return trimmed non-blank name, or empty
     */
    public static Optional<String> nonBlankName(final String name) {
        if (name == null) {
            return Optional.empty();
        }
        final String trimmed = name.trim();
        return trimmed.isEmpty() ? Optional.empty() : Optional.of(trimmed);
    }

    /**
     * Runs a single object creation operation wrapped with four-phase model-object lifecycle events.
     *
     * @param <T> created result type
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param parent optional parent reference
     * @param requestedName optional requested object name
     * @param action creation action
     * @param referenceExtractor extracts the created object reference from the result
     * @param nameExtractor extracts a display name from the result
     * @return result returned by {@code action}
     */
    public static <T> T runCreate(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final Optional<ModelObjectReference> parent,
            final Optional<String> requestedName,
            final Supplier<T> action,
            final Function<T, ModelObjectReference> referenceExtractor,
            final Function<T, String> nameExtractor) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(requestedName, "requestedName");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread()) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(action, ignored -> true);
        }
        final Optional<String> vetoReason = events.veto(
                ModelObjectLifecycleEvent.Operation.CREATE,
                kind,
                Optional.empty(),
                parent,
                Optional.empty(),
                requestedName);
        if (vetoReason.isPresent()) {
            throw vetoed("Create model object", vetoReason.orElseThrow());
        }
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(
                            ModelObjectLifecycleEvent.Operation.CREATE,
                            kind,
                            Optional.empty(),
                            parent,
                            Optional.empty(),
                            requestedName);
                    boolean succeeded = false;
                    Optional<ModelObjectReference> createdRef = Optional.empty();
                    String summary = null;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        if (result != null) {
                            createdRef = Optional.ofNullable(referenceExtractor.apply(result));
                            summary = nameExtractor.apply(result);
                        }
                        succeeded = true;
                        events.on(
                                ModelObjectLifecycleEvent.Operation.CREATE,
                                kind,
                                createdRef,
                                parent,
                                Optional.empty(),
                                nonBlankName(summary));
                        return result;
                    } catch (RuntimeException failure) {
                        succeeded = false;
                        summary = failure.getMessage();
                        throw failure;
                    } finally {
                        events.after(
                                ModelObjectLifecycleEvent.Operation.CREATE,
                                kind,
                                createdRef,
                                parent,
                                Optional.empty(),
                                succeeded,
                                nonBlankName(summary));
                    }
                },
                ignored -> true);
    }

    /**
     * Runs a homogeneous batch creation operation wrapped with four-phase model-object lifecycle events.
     *
     * @param <T> created item type
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param parents per-item parent references
     * @param requestedNames per-item requested names
     * @param action batch creation action
     * @param referenceExtractor extracts each created object reference
     * @param nameExtractor extracts each created object name
     * @return list returned by {@code action}
     */
    public static <T> List<T> runCreateMany(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final List<Optional<ModelObjectReference>> parents,
            final List<Optional<String>> requestedNames,
            final Supplier<List<T>> action,
            final Function<T, ModelObjectReference> referenceExtractor,
            final Function<T, String> nameExtractor) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(parents, "parents");
        Objects.requireNonNull(requestedNames, "requestedNames");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread() || requestedNames.isEmpty()) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(action, ignored -> true);
        }
        final int count = requestedNames.size();
        for (int i = 0; i < count; i++) {
            final Optional<ModelObjectReference> parent = i < parents.size() ? parents.get(i) : Optional.empty();
            final Optional<String> vetoReason = events.veto(
                    ModelObjectLifecycleEvent.Operation.CREATE,
                    kind,
                    Optional.empty(),
                    parent,
                    Optional.empty(),
                    requestedNames.get(i));
            if (vetoReason.isPresent()) {
                throw vetoed("Create model object", vetoReason.orElseThrow());
            }
        }
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    for (int i = 0; i < count; i++) {
                        final Optional<ModelObjectReference> parent =
                                i < parents.size() ? parents.get(i) : Optional.empty();
                        events.before(
                                ModelObjectLifecycleEvent.Operation.CREATE,
                                kind,
                                Optional.empty(),
                                parent,
                                Optional.empty(),
                                requestedNames.get(i));
                    }
                    boolean succeeded = false;
                    final List<Optional<ModelObjectReference>> refs = new ArrayList<>(count);
                    final List<Optional<String>> summaries = new ArrayList<>(count);
                    String failureSummary = null;
                    try {
                        final List<T> created = events.runWithinActiveScope(action);
                        for (int i = 0; i < count; i++) {
                            final T item = created != null && i < created.size() ? created.get(i) : null;
                            refs.add(
                                    item == null
                                            ? Optional.empty()
                                            : Optional.ofNullable(referenceExtractor.apply(item)));
                            summaries.add(item == null ? Optional.empty() : nonBlankName(nameExtractor.apply(item)));
                        }
                        succeeded = true;
                        for (int i = 0; i < count; i++) {
                            final Optional<ModelObjectReference> parent =
                                    i < parents.size() ? parents.get(i) : Optional.empty();
                            events.on(
                                    ModelObjectLifecycleEvent.Operation.CREATE,
                                    kind,
                                    refs.get(i),
                                    parent,
                                    Optional.empty(),
                                    summaries.get(i));
                        }
                        return created;
                    } catch (RuntimeException failure) {
                        succeeded = false;
                        failureSummary = failure.getMessage();
                        throw failure;
                    } finally {
                        for (int i = 0; i < count; i++) {
                            final Optional<ModelObjectReference> parent =
                                    i < parents.size() ? parents.get(i) : Optional.empty();
                            final Optional<ModelObjectReference> ref =
                                    succeeded && i < refs.size() ? refs.get(i) : Optional.empty();
                            final Optional<String> summary =
                                    succeeded && i < summaries.size() ? summaries.get(i) : nonBlankName(failureSummary);
                            events.after(
                                    ModelObjectLifecycleEvent.Operation.CREATE,
                                    kind,
                                    ref,
                                    parent,
                                    Optional.empty(),
                                    succeeded,
                                    summary);
                        }
                    }
                },
                ignored -> true);
    }

    /**
     * Runs a heterogeneous batch creation operation wrapped with four-phase model-object lifecycle events.
     *
     * @param <T> batch result type
     * @param events lifecycle event publisher, or {@code null}
     * @param requests creation requests
     * @param action batch creation action
     * @param createdExtractor extracts created object descriptors from the result
     * @return result returned by {@code action}
     */
    public static <T> T runCreateHeterogeneousBatch(
            final ModelObjectLifecycleEvents events,
            final List<CreateRequest> requests,
            final Supplier<T> action,
            final Function<T, List<CreatedObject>> createdExtractor) {
        Objects.requireNonNull(requests, "requests");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(createdExtractor, "createdExtractor");
        if (events == null || events.isActiveOnCurrentThread() || requests.isEmpty()) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(action, ignored -> true);
        }
        for (final CreateRequest request : requests) {
            final Optional<String> vetoReason = events.veto(
                    ModelObjectLifecycleEvent.Operation.CREATE,
                    request.kind(),
                    Optional.empty(),
                    request.parent(),
                    Optional.empty(),
                    request.requestedName());
            if (vetoReason.isPresent()) {
                throw vetoed("Create model object", vetoReason.orElseThrow());
            }
        }
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    for (final CreateRequest request : requests) {
                        events.before(
                                ModelObjectLifecycleEvent.Operation.CREATE,
                                request.kind(),
                                Optional.empty(),
                                request.parent(),
                                Optional.empty(),
                                request.requestedName());
                    }
                    boolean succeeded = false;
                    List<CreatedObject> createdObjects = List.of();
                    String failureSummary = null;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        if (result != null) {
                            final List<CreatedObject> extracted = createdExtractor.apply(result);
                            if (extracted != null) {
                                createdObjects = List.copyOf(extracted);
                            }
                        }
                        succeeded = true;
                        for (final CreatedObject created : createdObjects) {
                            events.on(
                                    ModelObjectLifecycleEvent.Operation.CREATE,
                                    created.kind(),
                                    Optional.ofNullable(created.reference()),
                                    Optional.empty(),
                                    Optional.empty(),
                                    created.summary());
                        }
                        return result;
                    } catch (RuntimeException failure) {
                        succeeded = false;
                        failureSummary = failure.getMessage();
                        throw failure;
                    } finally {
                        if (succeeded && !createdObjects.isEmpty()) {
                            for (final CreatedObject created : createdObjects) {
                                events.after(
                                        ModelObjectLifecycleEvent.Operation.CREATE,
                                        created.kind(),
                                        Optional.ofNullable(created.reference()),
                                        Optional.empty(),
                                        Optional.empty(),
                                        true,
                                        created.summary());
                            }
                        } else {
                            for (final CreateRequest request : requests) {
                                events.after(
                                        ModelObjectLifecycleEvent.Operation.CREATE,
                                        request.kind(),
                                        Optional.empty(),
                                        request.parent(),
                                        Optional.empty(),
                                        succeeded,
                                        succeeded ? request.requestedName() : nonBlankName(failureSummary));
                            }
                        }
                    }
                },
                ignored -> true);
    }

    /**
     * Runs a rename operation wrapped with four-phase model-object lifecycle events.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param target target object reference
     * @param requestedName requested new name
     * @param action rename action
     */
    public static void runRename(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final ModelObjectReference target,
            final String requestedName,
            final Runnable action) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread()) {
            dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(action);
            return;
        }
        final Optional<ModelObjectReference> targetOpt = Optional.of(target);
        final Optional<String> nameOpt = nonBlankName(requestedName);
        final Optional<String> vetoReason = events.veto(
                ModelObjectLifecycleEvent.Operation.RENAME,
                kind,
                targetOpt,
                Optional.empty(),
                Optional.empty(),
                nameOpt);
        if (vetoReason.isPresent()) {
            throw vetoed("Rename model object", vetoReason.orElseThrow());
        }
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            events.before(
                    ModelObjectLifecycleEvent.Operation.RENAME,
                    kind,
                    targetOpt,
                    Optional.empty(),
                    Optional.empty(),
                    nameOpt);
            boolean succeeded = false;
            String summary = null;
            try {
                events.runWithinActiveScope(action);
                succeeded = true;
                summary = nameOpt.orElse(null);
                events.on(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        targetOpt,
                        Optional.empty(),
                        Optional.empty(),
                        nonBlankName(summary));
            } catch (RuntimeException failure) {
                summary = failure.getMessage();
                throw failure;
            } finally {
                events.after(
                        ModelObjectLifecycleEvent.Operation.RENAME,
                        kind,
                        targetOpt,
                        Optional.empty(),
                        Optional.empty(),
                        succeeded,
                        nonBlankName(summary));
            }
        });
    }

    /**
     * Runs a reparent operation wrapped with four-phase model-object lifecycle events.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param target target object reference
     * @param parent optional new parent reference
     * @param action reparent action
     */
    public static void runReparent(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final ModelObjectReference target,
            final Optional<ModelObjectReference> parent,
            final Runnable action) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(parent, "parent");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread()) {
            dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(action);
            return;
        }
        final Optional<ModelObjectReference> targetOpt = Optional.of(target);
        final Optional<String> vetoReason = events.veto(
                ModelObjectLifecycleEvent.Operation.REPARENT,
                kind,
                targetOpt,
                parent,
                Optional.empty(),
                Optional.empty());
        if (vetoReason.isPresent()) {
            throw vetoed("Reparent model object", vetoReason.orElseThrow());
        }
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            events.before(
                    ModelObjectLifecycleEvent.Operation.REPARENT,
                    kind,
                    targetOpt,
                    parent,
                    Optional.empty(),
                    Optional.empty());
            boolean succeeded = false;
            String summary = null;
            try {
                events.runWithinActiveScope(action);
                succeeded = true;
                events.on(
                        ModelObjectLifecycleEvent.Operation.REPARENT,
                        kind,
                        targetOpt,
                        parent,
                        Optional.empty(),
                        Optional.empty());
            } catch (RuntimeException failure) {
                summary = failure.getMessage();
                throw failure;
            } finally {
                events.after(
                        ModelObjectLifecycleEvent.Operation.REPARENT,
                        kind,
                        targetOpt,
                        parent,
                        Optional.empty(),
                        succeeded,
                        nonBlankName(summary));
            }
        });
    }

    /**
     * Runs a delete operation wrapped with four-phase model-object lifecycle events.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param target target object reference
     * @param action delete action
     */
    public static void runDelete(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final ModelObjectReference target,
            final Runnable action) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread()) {
            dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(action);
            return;
        }
        final Optional<ModelObjectReference> targetOpt = Optional.of(target);
        final Optional<ModelObjectDeletePolicy> policyOpt = Optional.of(ModelObjectDeletePolicy.CASCADE);
        final Optional<String> vetoReason = events.veto(
                ModelObjectLifecycleEvent.Operation.DELETE,
                kind,
                targetOpt,
                Optional.empty(),
                policyOpt,
                Optional.empty());
        if (vetoReason.isPresent()) {
            throw vetoed("Delete model object", vetoReason.orElseThrow());
        }
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            events.before(
                    ModelObjectLifecycleEvent.Operation.DELETE,
                    kind,
                    targetOpt,
                    Optional.empty(),
                    policyOpt,
                    Optional.empty());
            boolean succeeded = false;
            String summary = null;
            try {
                events.runWithinActiveScope(action);
                succeeded = true;
                events.on(
                        ModelObjectLifecycleEvent.Operation.DELETE,
                        kind,
                        targetOpt,
                        Optional.empty(),
                        policyOpt,
                        Optional.empty());
            } catch (RuntimeException failure) {
                summary = failure.getMessage();
                throw failure;
            } finally {
                events.after(
                        ModelObjectLifecycleEvent.Operation.DELETE,
                        kind,
                        targetOpt,
                        Optional.empty(),
                        policyOpt,
                        succeeded,
                        nonBlankName(summary));
            }
        });
    }

    /**
     * Runs a delete-and-reflect operation wrapped with four-phase model-object lifecycle events.
     *
     * @param <T> result type
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param target target object reference
     * @param action delete-and-reflect action
     * @return result returned by {@code action}
     */
    public static <T> T runDeleteAndReflect(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final ModelObjectReference target,
            final Supplier<T> action) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread()) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(action, ignored -> true);
        }
        final Optional<ModelObjectReference> targetOpt = Optional.of(target);
        final Optional<ModelObjectDeletePolicy> policyOpt = Optional.of(ModelObjectDeletePolicy.REFLECT_TO_CHILDREN);
        final Optional<String> vetoReason = events.veto(
                ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN,
                kind,
                targetOpt,
                Optional.empty(),
                policyOpt,
                Optional.empty());
        if (vetoReason.isPresent()) {
            throw vetoed("Delete model object", vetoReason.orElseThrow());
        }
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(
                            ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN,
                            kind,
                            targetOpt,
                            Optional.empty(),
                            policyOpt,
                            Optional.empty());
                    boolean succeeded = false;
                    String summary = null;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        succeeded = true;
                        events.on(
                                ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN,
                                kind,
                                targetOpt,
                                Optional.empty(),
                                policyOpt,
                                Optional.empty());
                        return result;
                    } catch (RuntimeException failure) {
                        summary = failure.getMessage();
                        throw failure;
                    } finally {
                        events.after(
                                ModelObjectLifecycleEvent.Operation.DELETE_AND_REFLECT_TO_CHILDREN,
                                kind,
                                targetOpt,
                                Optional.empty(),
                                policyOpt,
                                succeeded,
                                nonBlankName(summary));
                    }
                },
                ignored -> true);
    }

    /**
     * Runs a mesh-edit operation wrapped with four-phase mesh-edit lifecycle events.
     *
     * @param <T> result type
     * @param events lifecycle event publisher, or {@code null}
     * @param operation mesh-edit operation kind
     * @param requestedCount requested target count
     * @param action mesh-edit action
     * @param succeededPredicate predicate testing whether the result succeeded
     * @return result returned by {@code action}
     */
    public static <T> T runMeshEdit(
            final MeshEditLifecycleEvents events,
            final MeshEditLifecycleEvent.Operation operation,
            final int requestedCount,
            final Supplier<T> action,
            final Predicate<T> succeededPredicate) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(succeededPredicate, "succeededPredicate");
        if (events == null || events.isActiveOnCurrentThread()) {
            return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(action, succeededPredicate);
        }
        final Optional<String> vetoReason = events.veto(operation, requestedCount);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException("Mesh edit was vetoed: " + vetoReason.orElseThrow());
        }
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    events.before(operation, requestedCount);
                    boolean succeeded = false;
                    try {
                        final T result = events.runWithinActiveScope(action);
                        succeeded = succeededPredicate.test(result);
                        if (succeeded) {
                            events.on(operation, requestedCount, false);
                        }
                        return result;
                    } finally {
                        events.after(operation, requestedCount, succeeded, false);
                    }
                },
                succeededPredicate);
    }

    /**
     * Single target descriptor for a pre-transaction atomic batch model-object lifecycle write.
     *
     * @param kind affected model object kind
     * @param target target object reference
     * @param requestedName optional requested name or identifier summary
     */
    public record BatchTargetRequest(
            ModelObjectKind kind, ModelObjectReference target, Optional<String> requestedName) {
        /**
         * Validates non-null components of a batch target request.
         *
         * @param kind affected model object kind
         * @param target target object reference
         * @param requestedName optional requested name or identifier summary
         */
        public BatchTargetRequest {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(target, "target");
            Objects.requireNonNull(requestedName, "requestedName");
        }
    }

    /**
     * Runs an identifier change operation wrapped with four-phase model-object lifecycle events.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param kind model object kind
     * @param target target object reference
     * @param requestedId requested new identifier
     * @param action identifier update action
     */
    public static void runSetId(
            final ModelObjectLifecycleEvents events,
            final ModelObjectKind kind,
            final ModelObjectReference target,
            final String requestedId,
            final Runnable action) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(action, "action");
        runBatchOperation(
                events,
                ModelObjectLifecycleEvent.Operation.SET_ID,
                "Set model object ID",
                List.of(new BatchTargetRequest(kind, target, nonBlankName(requestedId))),
                action);
    }

    /**
     * Runs a homogeneous batch rename operation with pre-transaction atomic veto checks.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param requests rename target requests
     * @param action batch rename action
     */
    public static void runRenameBatch(
            final ModelObjectLifecycleEvents events, final List<BatchTargetRequest> requests, final Runnable action) {
        runBatchOperation(events, ModelObjectLifecycleEvent.Operation.RENAME, "Rename model object", requests, action);
    }

    /**
     * Runs a batch clip-mask replacement operation with pre-transaction atomic veto checks.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param requests affected ArtMesh target requests
     * @param action batch clip-mask replacement action
     */
    public static void runReplaceClipMasks(
            final ModelObjectLifecycleEvents events, final List<BatchTargetRequest> requests, final Runnable action) {
        runBatchOperation(
                events,
                ModelObjectLifecycleEvent.Operation.REPLACE_CLIP_MASKS,
                "Replace ArtMesh clip masks",
                requests,
                action);
    }

    /**
     * Runs a batch draw-order shift operation with pre-transaction atomic veto checks.
     *
     * @param events lifecycle event publisher, or {@code null}
     * @param requests affected ArtMesh target requests
     * @param action batch draw-order shift action
     */
    public static void runShiftDrawOrders(
            final ModelObjectLifecycleEvents events, final List<BatchTargetRequest> requests, final Runnable action) {
        runBatchOperation(
                events,
                ModelObjectLifecycleEvent.Operation.SHIFT_DRAW_ORDERS,
                "Shift ArtMesh draw orders",
                requests,
                action);
    }

    private static void runBatchOperation(
            final ModelObjectLifecycleEvents events,
            final ModelObjectLifecycleEvent.Operation operation,
            final String operationLabel,
            final List<BatchTargetRequest> requests,
            final Runnable action) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(operationLabel, "operationLabel");
        Objects.requireNonNull(requests, "requests");
        Objects.requireNonNull(action, "action");
        if (events == null || events.isActiveOnCurrentThread() || requests.isEmpty()) {
            dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(action);
            return;
        }
        for (final BatchTargetRequest request : requests) {
            final Optional<String> vetoReason = events.veto(
                    operation,
                    request.kind(),
                    Optional.of(request.target()),
                    Optional.empty(),
                    Optional.empty(),
                    request.requestedName());
            if (vetoReason.isPresent()) {
                throw vetoed(operationLabel, vetoReason.orElseThrow());
            }
        }
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            for (final BatchTargetRequest request : requests) {
                events.before(
                        operation,
                        request.kind(),
                        Optional.of(request.target()),
                        Optional.empty(),
                        Optional.empty(),
                        request.requestedName());
            }
            boolean succeeded = false;
            String failureSummary = null;
            try {
                events.runWithinActiveScope(action);
                succeeded = true;
                for (final BatchTargetRequest request : requests) {
                    events.on(
                            operation,
                            request.kind(),
                            Optional.of(request.target()),
                            Optional.empty(),
                            Optional.empty(),
                            request.requestedName());
                }
            } catch (RuntimeException failure) {
                failureSummary = failure.getMessage();
                throw failure;
            } finally {
                final Optional<String> failureOpt = nonBlankName(failureSummary);
                for (final BatchTargetRequest request : requests) {
                    events.after(
                            operation,
                            request.kind(),
                            Optional.of(request.target()),
                            Optional.empty(),
                            Optional.empty(),
                            succeeded,
                            succeeded ? request.requestedName() : failureOpt);
                }
            }
        });
    }

    /**
     * Builds a conflict {@link ModelObjectOperationException} for a vetoed lifecycle operation.
     *
     * @param operation human-readable operation label
     * @param reason cancellation reason supplied by the veto subscriber
     * @return conflict exception describing the veto
     */
    public static ModelObjectOperationException vetoed(final String operation, final String reason) {
        return new ModelObjectOperationException(
                ModelObjectOperationException.Code.CONFLICT, operation + " was vetoed: " + reason);
    }
}
