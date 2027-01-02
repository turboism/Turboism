package dev.turboism.adapter.cubism.editor.history;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectHierarchyEditSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartStructureSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryRelationChange;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Captures one direct native hierarchy relation around a verified object-hierarchy mutation.
 *
 * <p>The helper dispatches exclusively through declarative prebound handles in
 * {@link GeneratedHierarchyRelationCaptureCallSites}. It freezes the child and old direct parent
 * before mutation, then obtains the after endpoint from the native direct getter after mutation.
 * The requested parent is an admission operand and is never used as the after fact.</p>
 */
public final class HierarchyRelationCapture {
    private static final String OPERATION_ID = "history.relation.set-parent";
    private static final String PART_CHILDREN_ALIAS = "cubism.editor-model.part-source.children";

    private HierarchyRelationCapture() {}

    /** The non-mutating outcome selected by the preflight. */
    public enum Decision {
        /** Capture. */
        CAPTURE,
        /** No change. */
        NO_CHANGE,
        /** Reorder. */
        REORDER
    }

    /**
     * Prepares one relation contribution. An empty result means that this exact host does not
     * prove the initial target-to-target relation (for example an unnormalized root), so the
     * caller must retain its existing legacy writer.
     *
     * @param resolver the resolver
     * @param binding the binding
     * @param bindingSupplier the binding supplier
     * @param modelSource the model source
     * @param childSource the child source
     * @param requestedParentSource the requested parent source
     * @param parentIsDeformer whether parent is deformer is enabled
     * @param requestedIndex the requested index
     * @param kindLabel the kind label
     * @return the prepare
     */
    public static Optional<Plan> prepare(
            final VerifiedMemberResolver resolver,
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final Object modelSource,
            final Object childSource,
            final Object requestedParentSource,
            final boolean parentIsDeformer,
            final int requestedIndex,
            final String kindLabel) {
        final VerifiedMemberResolver checkedResolver = Objects.requireNonNull(resolver, "resolver");
        final EditorAuthoringTransactionCoordinator.Binding checkedBinding = Objects.requireNonNull(binding, "binding");
        final Supplier<EditorAuthoringTransactionCoordinator.Binding> checkedSupplier =
                Objects.requireNonNull(bindingSupplier, "bindingSupplier");
        Objects.requireNonNull(modelSource, "modelSource");
        Objects.requireNonNull(childSource, "childSource");
        Objects.requireNonNull(requestedParentSource, "requestedParentSource");
        final String checkedKindLabel = requireText(kindLabel, "kindLabel");
        requireSameBinding(checkedBinding, checkedSupplier);

        if (childSource == requestedParentSource) {
            throw new IllegalArgumentException("an object cannot be its own parent");
        }

        return withHandles(checkedResolver, sites -> {
            final ObjectType childType = objectType(sites, childSource);
            final ObjectType requestedParentType = objectType(sites, requestedParentSource);
            validateParenting(childType, requestedParentType, parentIsDeformer);
            requireActive(sites, modelSource, childSource, childType, "child");
            requireActive(sites, modelSource, requestedParentSource, requestedParentType, "parent");

            final HistoryTarget childTarget = target(sites, childSource, childType);
            final HistoryTarget requestedParentTarget = target(sites, requestedParentSource, requestedParentType);
            rejectSelfTarget(childTarget, requestedParentTarget, "requested parent");

            final Family requestedFamily = parentIsDeformer ? Family.DEFORMER_PARENT : Family.PART_MEMBERSHIP;
            final DirectRelation before =
                    directRelation(checkedResolver, sites, modelSource, childSource, requestedFamily, true);
            if (before.family() == Family.UNKNOWN) {
                if (requestedFamily != Family.DEFORMER_PARENT) {
                    // Part-root normalization is intentionally not guessed: the host exposes an
                    // internal __RootPart__ next to a genuine "no parent" state, so the legacy
                    // writer stays the fallback there.
                    return Optional.empty();
                }
                // A child with no direct Deformer parent is exactly at the Deformer root, so the
                // attach is captured as ROOT -> TARGET.
                return Optional.of(new Plan(
                        Decision.CAPTURE,
                        checkedResolver,
                        checkedBinding,
                        checkedSupplier,
                        modelSource,
                        childSource,
                        requestedParentSource,
                        requestedIndex,
                        checkedKindLabel,
                        childTarget,
                        null,
                        before,
                        relationKind(requestedFamily)));
            }
            if (before.family() == Family.PART_MEMBERSHIP && before.index() < 0) {
                // A Part compensation must preserve its exact old child position. Do not use a
                // guessed index when the exact children getter is not admitted by this resolver.
                return Optional.empty();
            }

            final HistoryTarget beforeTarget = target(sites, before.parent(), objectType(sites, before.parent()));
            rejectSelfTarget(childTarget, beforeTarget, "old parent");

            if (before.parent() == requestedParentSource) {
                if (before.family() != requestedFamily) {
                    throw new IllegalStateException("native direct parent families disagree");
                }
                if (requestedFamily == Family.DEFORMER_PARENT) {
                    return Optional.of(new Plan(
                            Decision.NO_CHANGE,
                            checkedResolver,
                            checkedBinding,
                            checkedSupplier,
                            modelSource,
                            childSource,
                            requestedParentSource,
                            requestedIndex,
                            checkedKindLabel,
                            childTarget,
                            beforeTarget,
                            before,
                            relationKind(requestedFamily)));
                }
                final List<?> children = children(checkedResolver, sites, requestedParentSource);
                if (children == null) return Optional.empty();
                final int effectiveIndex = effectiveIndex(children, childSource, requestedIndex);
                if (before.index() == effectiveIndex) {
                    return Optional.of(new Plan(
                            Decision.NO_CHANGE,
                            checkedResolver,
                            checkedBinding,
                            checkedSupplier,
                            modelSource,
                            childSource,
                            requestedParentSource,
                            requestedIndex,
                            checkedKindLabel,
                            childTarget,
                            beforeTarget,
                            before,
                            relationKind(requestedFamily)));
                }
                return Optional.of(new Plan(
                        Decision.REORDER,
                        checkedResolver,
                        checkedBinding,
                        checkedSupplier,
                        modelSource,
                        childSource,
                        requestedParentSource,
                        requestedIndex,
                        checkedKindLabel,
                        childTarget,
                        beforeTarget,
                        before,
                        relationKind(requestedFamily)));
            }

            final HistoryRelationChange.Kind relationKind = relationKind(requestedFamily);
            return Optional.of(new Plan(
                    Decision.CAPTURE,
                    checkedResolver,
                    checkedBinding,
                    checkedSupplier,
                    modelSource,
                    childSource,
                    requestedParentSource,
                    requestedIndex,
                    checkedKindLabel,
                    childTarget,
                    beforeTarget,
                    before,
                    relationKind));
        });
    }

    private static void requireSameBinding(
            final EditorAuthoringTransactionCoordinator.Binding expected,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> supplier) {
        final EditorAuthoringTransactionCoordinator.Binding actual =
                Objects.requireNonNull(supplier.get(), "authoring binding");
        if (!expected.equals(actual)) {
            throw new IllegalStateException("authoring binding changed before hierarchy capture");
        }
    }

    private static void validateParenting(
            final ObjectType childType, final ObjectType parentType, final boolean parentIsDeformer) {
        final HistoryRelationChange.Kind kind = parentIsDeformer
                ? HistoryRelationChange.Kind.DEFORMER_PARENT
                : HistoryRelationChange.Kind.PART_MEMBERSHIP;
        if (!kind.isLegalRelation(childType.historyType(), parentType.historyType())) {
            throw new IllegalArgumentException(
                    (parentIsDeformer ? "invalid Deformer parent for " : "invalid Part parent for ")
                            + childType.historyType());
        }
    }

    private static void requireActive(
            final GeneratedHierarchyRelationCaptureCallSites sites,
            final Object modelSource,
            final Object source,
            final ObjectType type,
            final String role) {
        final Object raw =
                switch (type) {
                    case PART -> sites.modelSourceParts().invoke(modelSource);
                    case ART_MESH -> sites.modelSourceAllArtMeshes().invoke(modelSource);
                    case ART_PATH -> {
                        if (!sites.hasModelSourceAllArtPaths()) {
                            throw unavailable("Editor " + role + " source collection is unavailable.");
                        }
                        yield sites.modelSourceAllArtPaths().invoke(modelSource);
                    }
                    case WARP_DEFORMER, ROTATION_DEFORMER ->
                        sites.modelSourceAllDeformers().invoke(modelSource);
                    case GLUE -> {
                        if (!sites.hasModelSourceAllGlues()) {
                            throw unavailable("Editor " + role + " source collection is unavailable.");
                        }
                        yield sites.modelSourceAllGlues().invoke(modelSource);
                    }
                    case ALIAS -> {
                        if (!sites.hasModelSourceAllAliases()) {
                            throw unavailable("Editor " + role + " source collection is unavailable.");
                        }
                        yield sites.modelSourceAllAliases().invoke(modelSource);
                    }
                };
        if (!(raw instanceof List<?> sources)) {
            throw unavailable("Editor " + role + " source collection is unavailable.");
        }
        if (sources.stream().noneMatch(candidate -> candidate == source)) {
            throw new IllegalStateException("Editor " + role + " is absent from the active model source collection.");
        }
    }

    private static DirectRelation directRelation(
            final VerifiedMemberResolver resolver,
            final GeneratedHierarchyRelationCaptureCallSites sites,
            final Object modelSource,
            final Object childSource,
            final Family family,
            final boolean requirePartIndex) {
        if (family == Family.PART_MEMBERSHIP) {
            final Object partParent = sites.partSourceParent().invoke(childSource);
            if (partParent != null && !sites.partSourceClass().isInstance(partParent)) {
                throw unavailable("Editor direct Part parent has an invalid source type.");
            }
            if (partParent == null) return new DirectRelation(Family.UNKNOWN, null, -1);
            final int index = requirePartIndex ? childIndex(resolver, sites, partParent, childSource) : -1;
            requireActive(sites, modelSource, partParent, ObjectType.PART, "direct Part parent");
            return new DirectRelation(Family.PART_MEMBERSHIP, partParent, index);
        }
        if (family == Family.DEFORMER_PARENT) {
            final Object deformerParent =
                    sites.parameterControllableSourceTargetDeformerSource().invoke(childSource);
            if (deformerParent != null && !isDeformerSource(sites, deformerParent)) {
                throw unavailable("Editor direct Deformer parent has an invalid source type.");
            }
            if (deformerParent == null) return new DirectRelation(Family.UNKNOWN, null, -1);
            final ObjectType parentType = objectType(sites, deformerParent);
            requireActive(sites, modelSource, deformerParent, parentType, "direct Deformer parent");
            return new DirectRelation(Family.DEFORMER_PARENT, deformerParent, -1);
        }
        throw new IllegalArgumentException("unknown direct relation family");
    }

    private static boolean isDeformerSource(
            final GeneratedHierarchyRelationCaptureCallSites sites, final Object source) {
        return sites.warpSourceClass().isInstance(source)
                || sites.rotationSourceClass().isInstance(source);
    }

    private static int childIndex(
            final VerifiedMemberResolver resolver,
            final GeneratedHierarchyRelationCaptureCallSites sites,
            final Object partSource,
            final Object childSource) {
        final List<?> children = children(resolver, sites, partSource);
        if (children == null) return -1;
        int found = -1;
        for (int index = 0; index < children.size(); index++) {
            if (children.get(index) == childSource) {
                if (found >= 0) {
                    throw unavailable("Editor direct Part parent contains a duplicate child.");
                }
                found = index;
            }
        }
        if (found < 0) {
            throw unavailable("Editor object is absent from its declared Part parent.");
        }
        return found;
    }

    private static List<?> children(
            final VerifiedMemberResolver resolver,
            final GeneratedHierarchyRelationCaptureCallSites sites,
            final Object partSource) {
        if (!childrenAuthorized(resolver)) return null;
        final Object raw = sites.partSourceChildren().invoke(partSource);
        if (!(raw instanceof List<?> values)) {
            throw unavailable("Editor Part children are unavailable.");
        }
        return List.copyOf(values);
    }

    private static boolean childrenAuthorized(final VerifiedMemberResolver resolver) {
        final Set<String> aliases = Set.of(PART_CHILDREN_ALIAS);
        return resolver.authorizesFeature(
                        EditorObjectHierarchyEditSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectHierarchyEditSelectorContract.CAPABILITY_ID,
                        aliases)
                || resolver.authorizesFeature(
                        EditorPartStructureSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartStructureSelectorContract.CAPABILITY_ID,
                        aliases);
    }

    private static int effectiveIndex(final List<?> children, final Object childSource, final int requestedIndex) {
        int oldIndex = -1;
        int occurrences = 0;
        for (int index = 0; index < children.size(); index++) {
            if (children.get(index) == childSource) {
                oldIndex = index;
                occurrences++;
            }
        }
        if (occurrences != 1) {
            throw unavailable("Editor same-parent ordering is not a unique child relation.");
        }
        final int remaining = children.size() - 1;
        if (requestedIndex < 0) return remaining;
        return Math.min(requestedIndex, remaining);
    }

    private static ObjectType objectType(final GeneratedHierarchyRelationCaptureCallSites sites, final Object source) {
        if (sites.partSourceClass().isInstance(source)) {
            return ObjectType.PART;
        }
        if (sites.artMeshSourceClass().isInstance(source)) {
            return ObjectType.ART_MESH;
        }
        if (sites.hasArtPathSourceClass() && sites.artPathSourceClass().isInstance(source)) {
            return ObjectType.ART_PATH;
        }
        if (sites.warpSourceClass().isInstance(source)) {
            return ObjectType.WARP_DEFORMER;
        }
        if (sites.rotationSourceClass().isInstance(source)) {
            return ObjectType.ROTATION_DEFORMER;
        }
        if (sites.hasGlueSourceClass() && sites.glueSourceClass().isInstance(source)) {
            return ObjectType.GLUE;
        }
        if (sites.hasAliasSourceClass() && sites.aliasSourceClass().isInstance(source)) {
            return ObjectType.ALIAS;
        }
        throw unavailable("Editor hierarchy source has an unsupported exact type.");
    }

    private static HistoryTarget target(
            final GeneratedHierarchyRelationCaptureCallSites sites, final Object source, final ObjectType type) {
        final Object id = sites.parameterControllableSourceId().invoke(source);
        final Object rawValue = sites.idValue().invoke(id);
        if (!(rawValue instanceof String value) || value.isBlank()) {
            throw unavailable("Editor hierarchy source ID is invalid.");
        }
        final Object rawName = sites.parameterControllableSourceLocalName().invoke(source);
        final Optional<String> name =
                rawName instanceof String nameValue && !nameValue.isBlank() ? Optional.of(nameValue) : Optional.empty();
        return new HistoryTarget(type.historyType(), Optional.of(value), name);
    }

    private static <T> T withHandles(
            final VerifiedMemberResolver resolver,
            final Function<GeneratedHierarchyRelationCaptureCallSites, T> action) {
        try (GeneratedHierarchyRelationCaptureCallSites sites =
                GeneratedHierarchyRelationCaptureCallSites.bind(resolver)) {
            return action.apply(sites);
        }
    }

    private static void withHandlesVoid(
            final VerifiedMemberResolver resolver, final Consumer<GeneratedHierarchyRelationCaptureCallSites> action) {
        try (GeneratedHierarchyRelationCaptureCallSites sites =
                GeneratedHierarchyRelationCaptureCallSites.bind(resolver)) {
            action.accept(sites);
        }
    }

    private static void rejectSelfTarget(final HistoryTarget child, final HistoryTarget parent, final String role) {
        if (child.type().equals(parent.type()) && child.id().equals(parent.id())) {
            throw new IllegalArgumentException("a hierarchy relation cannot target the child as its " + role);
        }
    }

    private static HistoryRelationChange.Kind relationKind(final Family family) {
        return switch (family) {
            case PART_MEMBERSHIP -> HistoryRelationChange.Kind.PART_MEMBERSHIP;
            case DEFORMER_PARENT -> HistoryRelationChange.Kind.DEFORMER_PARENT;
            case UNKNOWN -> throw new IllegalArgumentException("unknown relation family");
        };
    }

    private static String requireText(final String value, final String name) {
        final String checked = Objects.requireNonNull(value, name).strip();
        if (checked.isEmpty()) throw new IllegalArgumentException(name + " must not be blank");
        return checked;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    private enum Family {
        PART_MEMBERSHIP,
        DEFORMER_PARENT,
        UNKNOWN
    }

    private enum ObjectType {
        PART("PART"),
        ART_MESH("ART_MESH"),
        ART_PATH("ART_PATH"),
        WARP_DEFORMER("WARP_DEFORMER"),
        ROTATION_DEFORMER("ROTATION_DEFORMER"),
        GLUE("GLUE"),
        ALIAS("ALIAS");

        private final String historyType;

        ObjectType(final String historyType) {
            this.historyType = historyType;
        }

        String historyType() {
            return historyType;
        }
    }

    private record DirectRelation(Family family, Object parent, int index) {}

    /** Immutable plan retained until the native contribution is admitted. */
    public static final class Plan {
        private final Decision decision;
        private final VerifiedMemberResolver resolver;
        private final EditorAuthoringTransactionCoordinator.Binding binding;
        private final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier;
        private final Object modelSource;
        private final Object childSource;
        private final Object requestedParentSource;
        private final int requestedIndex;
        private final String kindLabel;
        private final HistoryTarget childTarget;
        private final HistoryTarget beforeTarget;
        private final DirectRelation before;
        private final HistoryRelationChange.Kind relationKind;
        private final String label;
        private final HistoryRelationChange.Endpoint beforeEndpoint;
        private final HistoryEntryDetail pending;

        private Plan(
                final Decision decision,
                final VerifiedMemberResolver resolver,
                final EditorAuthoringTransactionCoordinator.Binding binding,
                final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
                final Object modelSource,
                final Object childSource,
                final Object requestedParentSource,
                final int requestedIndex,
                final String kindLabel,
                final HistoryTarget childTarget,
                final HistoryTarget beforeTarget,
                final DirectRelation before,
                final HistoryRelationChange.Kind relationKind) {
            this.decision = Objects.requireNonNull(decision, "decision");
            this.resolver = resolver;
            this.binding = binding;
            this.bindingSupplier = bindingSupplier;
            this.modelSource = modelSource;
            this.childSource = childSource;
            this.requestedParentSource = requestedParentSource;
            this.requestedIndex = requestedIndex;
            this.kindLabel = kindLabel;
            this.childTarget = childTarget;
            this.beforeTarget = beforeTarget;
            this.before = before;
            this.relationKind = Objects.requireNonNull(relationKind, "relationKind");
            this.label = "Turboism: Set Parent " + kindLabel;
            this.beforeEndpoint = before.family() == Family.UNKNOWN
                    ? rootEndpoint()
                    : new HistoryRelationChange.Endpoint(HistoryRelationChange.State.TARGET, Optional.of(beforeTarget));
            final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), OPERATION_ID);
            final HistoryRelationChange relation =
                    new HistoryRelationChange(relationKind, beforeEndpoint, unknownEndpoint());
            this.pending = detail(
                    label,
                    origin,
                    childTarget,
                    relation,
                    HistoryAction.DetailLevel.PARTIAL,
                    Optional.of("history.relation.after-pending"));
        }

        /**
         * Returns whether the caller should capture, no-op, or retain legacy reorder behavior.
         *
         * @return the decision
         */
        public Decision decision() {
            return decision;
        }

        /**
         * Returns whether the native attach must go through the host Part handler.
         *
         * <p>Part membership is parent-side state. {@code CPartSource.addChild} changes both parents
         * without recording restorable state, so Undo of a captured row leaves the Part parent
         * unchanged on exact 5.3.02 hosts (verified: the native DOCUMENT entry moves, both cached
         * and freshly read parents stay on the new Part, while child-side state such as parameters,
         * ArtMesh colour and Deformer parent does restore). {@code PartHandler.addPartChild}
         * performs the same detach/attach and returns the Undo entry that restores it.</p>
         *
         * @return {@code true} if attaches through part handler succeeds
         */
        public boolean attachesThroughPartHandler() {
            return relationKind == HistoryRelationChange.Kind.PART_MEMBERSHIP;
        }

        /**
         * Returns the requested parent Part, when this plan captures Part membership.
         *
         * @return the requested membership parent
         */
        public Optional<Object> requestedMembershipParent() {
            if (relationKind != HistoryRelationChange.Kind.PART_MEMBERSHIP) {
                return Optional.empty();
            }
            return Optional.of(requestedParentSource);
        }

        /**
         * Returns the requested insertion index; negative appends.
         *
         * @return the requested index
         */
        public int requestedIndex() {
            return requestedIndex;
        }

        /**
         * Returns the native mutation for a capture whose Undo admission does not already perform
         * it. A Part-handler admission attaches the child itself.
         *
         * @return the native mutation
         */
        public Runnable nativeMutation() {
            return this::mutateNative;
        }

        /**
         * Builds the coordinator contribution for a captured relation.
         *
         * @param undoAdmission admits the native Undo entry; a Part-handler admission also applies
         *                      the native attach, in which case {@code nativeMutation} is a no-op
         * @param nativeMutation the native mutation to run when the admission only records state
         * @return the contribution
         */
        public EditorUndoContribution contribution(
                final EditorUndoContribution.UndoAdmission undoAdmission, final Runnable nativeMutation) {
            if (decision != Decision.CAPTURE) {
                throw new IllegalStateException("a non-capture hierarchy plan has no contribution");
            }
            final String targetIdentity = binding.modelIdentity() + ":hierarchy:" + childTarget.type() + ":"
                    + childTarget.id().orElseThrow();
            if (targetIdentity.length() > 256) {
                throw new IllegalArgumentException("hierarchy target identity is too long");
            }
            return new EditorUndoContribution(
                            OPERATION_ID,
                            targetIdentity,
                            label,
                            undoAdmission,
                            nativeMutation,
                            this::applied,
                            this::compensate,
                            this::restored,
                            EnumSet.of(
                                    EditorRefreshRequirement.MODEL_INSTANCES,
                                    EditorRefreshRequirement.DEFORMER_PALETTE,
                                    EditorRefreshRequirement.CANVAS,
                                    EditorRefreshRequirement.MARK_DIRTY),
                            pending)
                    .withCaptureAfter(this::captureAfter);
        }

        private void mutateNative() {
            requireCurrentBinding();
            withHandlesVoid(resolver, sites -> {
                if (relationKind == HistoryRelationChange.Kind.DEFORMER_PARENT) {
                    final Object parentGuid =
                            sites.parameterControllableSourceGuid().invoke(requestedParentSource);
                    sites.parameterControllableSourceSetTargetDeformerGuid().invoke(childSource, parentGuid);
                } else {
                    sites.partSourceAddChild()
                            .invoke(requestedParentSource, childSource, Integer.valueOf(requestedIndex));
                }
            });
        }

        private boolean applied() {
            requireCurrentBinding();
            return withHandles(resolver, sites -> {
                final DirectRelation actual =
                        directRelation(resolver, sites, modelSource, childSource, readFamily(), false);
                if (before.family() == Family.UNKNOWN) {
                    return actual.family() != Family.UNKNOWN && actual.parent() == requestedParentSource;
                }
                return actual.family() == before.family() && actual.parent() == requestedParentSource;
            });
        }

        /**
         * Returns the direct-relation family the native readback must use. A ROOT before-state only
         * exists for the Deformer family, where absence of a direct parent is exact.
         */
        private Family readFamily() {
            return before.family() == Family.UNKNOWN ? Family.DEFORMER_PARENT : before.family();
        }

        private void compensate() {
            requireCurrentBinding();
            withHandlesVoid(resolver, sites -> {
                switch (before.family()) {
                    case PART_MEMBERSHIP ->
                        sites.partSourceAddChild()
                                .invoke(before.parent(), childSource, Integer.valueOf(before.index()));
                    case DEFORMER_PARENT -> {
                        final Object oldGuid =
                                sites.parameterControllableSourceGuid().invoke(before.parent());
                        sites.parameterControllableSourceSetTargetDeformerGuid().invoke(childSource, oldGuid);
                    }
                    case UNKNOWN -> {
                        // ROOT -> TARGET: the rollback detaches the Deformer parent again. The plain
                        // setter mirrors the attach route, and no Undo entry is registered while a
                        // failed contribution is being compensated.
                        final Object companion = sites.deformerGuidCompanion().readStatic();
                        final Object rootGuid = sites.deformerGuidRoot().invoke(companion);
                        sites.parameterControllableSourceSetTargetDeformerGuid().invoke(childSource, rootGuid);
                    }
                }
            });
        }

        private boolean restored() {
            requireCurrentBinding();
            return withHandles(resolver, sites -> {
                final DirectRelation actual = directRelation(
                        resolver,
                        sites,
                        modelSource,
                        childSource,
                        readFamily(),
                        before.family() == Family.PART_MEMBERSHIP);
                if (actual.family() != before.family() || actual.parent() != before.parent()) return false;
                return before.family() != Family.PART_MEMBERSHIP || actual.index() == before.index();
            });
        }

        private HistoryEntryDetail captureAfter() {
            requireCurrentBinding();
            return withHandles(resolver, sites -> {
                final DirectRelation actual =
                        directRelation(resolver, sites, modelSource, childSource, readFamily(), false);
                final HistoryRelationChange.Endpoint afterEndpoint;
                if (actual.family() == Family.UNKNOWN) {
                    afterEndpoint = unknownEndpoint();
                } else {
                    final ObjectType actualType = objectType(sites, actual.parent());
                    final HistoryTarget actualTarget = target(sites, actual.parent(), actualType);
                    afterEndpoint = new HistoryRelationChange.Endpoint(
                            HistoryRelationChange.State.TARGET, Optional.of(actualTarget));
                }
                final HistoryRelationChange relation =
                        new HistoryRelationChange(relationKind, beforeEndpoint, afterEndpoint);
                final HistoryOrigin origin = HistoryOrigin.turboism(binding.pluginId(), OPERATION_ID);
                final boolean full = fullRelation(childTarget, beforeEndpoint, afterEndpoint, relationKind);
                return detail(
                        label,
                        origin,
                        childTarget,
                        relation,
                        full ? HistoryAction.DetailLevel.FULL : HistoryAction.DetailLevel.PARTIAL,
                        full
                                ? Optional.empty()
                                : Optional.of(degradation(beforeEndpoint, afterEndpoint, relationKind)));
            });
        }

        private void requireCurrentBinding() {
            final EditorAuthoringTransactionCoordinator.Binding actual =
                    Objects.requireNonNull(bindingSupplier.get(), "authoring binding");
            if (!binding.equals(actual)) {
                throw new IllegalStateException("hierarchy relation binding changed during authoring");
            }
        }
    }

    private static HistoryRelationChange.Endpoint rootEndpoint() {
        return new HistoryRelationChange.Endpoint(HistoryRelationChange.State.ROOT, Optional.empty());
    }

    private static HistoryRelationChange.Endpoint unknownEndpoint() {
        return new HistoryRelationChange.Endpoint(HistoryRelationChange.State.UNKNOWN, Optional.empty());
    }

    private static boolean fullRelation(
            final HistoryTarget child,
            final HistoryRelationChange.Endpoint before,
            final HistoryRelationChange.Endpoint after,
            final HistoryRelationChange.Kind kind) {
        if (child.id().isEmpty() || child.displayName().isEmpty()) return false;
        if (!kind.isLegalChildType(child.type())) return false;
        if (after.state() != HistoryRelationChange.State.TARGET) return false;
        final HistoryTarget newTarget = after.target().orElseThrow();
        if (newTarget.id().isEmpty() || newTarget.displayName().isEmpty()) return false;
        if (!kind.isLegalParentType(newTarget.type())) return false;
        if (sameTargetAsChild(child, newTarget)) return false;
        if (before.state() == HistoryRelationChange.State.ROOT) {
            // A child without a direct Deformer parent is exactly at root; an undocumented root
            // stays out of Part membership, whose host root is the internal __RootPart__.
            return kind == HistoryRelationChange.Kind.DEFORMER_PARENT && !sameEndpointIdentity(before, after);
        }
        if (before.state() != HistoryRelationChange.State.TARGET) return false;
        final HistoryTarget oldTarget = before.target().orElseThrow();
        if (oldTarget.id().isEmpty() || oldTarget.displayName().isEmpty()) return false;
        if (!kind.isLegalParentType(oldTarget.type())) return false;
        if (sameTargetAsChild(child, oldTarget)) return false;
        return !sameEndpointIdentity(before, after);
    }

    private static boolean sameTargetAsChild(final HistoryTarget child, final HistoryTarget target) {
        return child.type().equals(target.type()) && child.id().equals(target.id());
    }

    private static boolean sameEndpointIdentity(
            final HistoryRelationChange.Endpoint left, final HistoryRelationChange.Endpoint right) {
        if (left.state() != right.state()) return false;
        if (left.state() != HistoryRelationChange.State.TARGET) return true;
        final HistoryTarget leftTarget = left.target().orElseThrow();
        final HistoryTarget rightTarget = right.target().orElseThrow();
        return leftTarget.type().equals(rightTarget.type()) && leftTarget.id().equals(rightTarget.id());
    }

    private static String degradation(
            final HistoryRelationChange.Endpoint before,
            final HistoryRelationChange.Endpoint after,
            final HistoryRelationChange.Kind kind) {
        if (after.state() == HistoryRelationChange.State.UNKNOWN) {
            return "history.relation.after-unknown";
        }
        if (before.state() == HistoryRelationChange.State.UNKNOWN) {
            return "history.relation.before-unknown";
        }
        final HistoryTarget oldTarget = before.target().orElseThrow();
        final HistoryTarget newTarget = after.target().orElseThrow();
        if (oldTarget.displayName().isEmpty() || newTarget.displayName().isEmpty()) {
            return "history.relation.name-unavailable";
        }
        if (!kind.isLegalParentType(oldTarget.type()) || !kind.isLegalParentType(newTarget.type())) {
            return "history.relation.endpoint-unverified";
        }
        if (sameEndpointIdentity(before, after)) return "history.relation.identity-unchanged";
        return "history.relation.partial";
    }

    private static HistoryEntryDetail detail(
            final String label,
            final HistoryOrigin origin,
            final HistoryTarget child,
            final HistoryRelationChange relation,
            final HistoryAction.DetailLevel level,
            final Optional<String> degradation) {
        final HistoryChange change = new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                Optional.of(relation));
        return new HistoryEntryDetail(
                label, level, origin, List.of(child), List.of(change), Optional.empty(), degradation);
    }
}
