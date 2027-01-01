package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterCombinedWriteSelectorContract;
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/** Verified Editor-native four-corner parameter pairing operations. */
public final class EditorParameterCombinedAccess implements AutoCloseable {

    private static final String OPERATION_ID = "cubism.parameter.combine-edit";
    private static final String ACTION_NAME = "Turboism: Edit Combined Parameters";

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorParameterCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final ParameterSourceLookup sourceLookup;
    private final EditorAuthoringWriter authoringWriter;
    private volatile ParameterStructureLifecycleEvents lifecycleEvents = new ParameterStructureLifecycleEvents();

    /**
     * Creates a new editor parameter combined access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param sourceLookup source lookup
     * @param authoringWriter authoring writer
     */
    public EditorParameterCombinedAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final ParameterSourceLookup sourceLookup,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, sourceLookup, authoringWriter, null);
    }

    /**
     * Creates a new editor parameter combined access instance sharing a session call-site table.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param sourceLookup source lookup
     * @param authoringWriter authoring writer
     * @param sharedCallSites optional shared call-site table owned by the caller
     */
    public EditorParameterCombinedAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final ParameterSourceLookup sourceLookup,
            final EditorAuthoringWriter authoringWriter,
            final GeneratedEditorParameterCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites =
                sharedCallSites != null ? sharedCallSites : GeneratedEditorParameterCallSites.bind(this.resolver);
        this.ownsCallSites = sharedCallSites == null;
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.sourceLookup = Objects.requireNonNull(sourceLookup, "sourceLookup");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Binds the session lifecycle event publisher for parameter combine and uncombine writes.
     *
     * @param events the lifecycle event publisher owned by the host session
     */
    public void bindLifecycleEvents(final ParameterStructureLifecycleEvents events) {
        this.lifecycleEvents = events != null ? events : new ParameterStructureLifecycleEvents();
    }

    /**
     * Performs partner on the active editor adapter.
     *
     * @param expectedIdentity expected identity
     * @param expectedModel expected model
     * @param id id
     * @return partner result
     */
    public Optional<ParameterId> partner(
            final String expectedIdentity, final Object expectedModel, final ParameterId id) {
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        final Object source = sourceLookup.source(expectedModel, id);
        final PairBinding pair = pairBinding(source);
        if (pair == null) {
            return Optional.empty();
        }
        final Object partner = pair.first() == source ? pair.second() : pair.first();
        return Optional.of(sourceId(partner));
    }

    /**
     * Performs combine on the active editor adapter.
     *
     * @param expectedIdentity expected identity
     * @param expectedModel expected model
     * @param id id
     * @param partnerId partner id
     */
    public void combine(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId id,
            final ParameterId partnerId) {
        EditorHostThread.dispatch("Cubism parameter combine", () -> {
            combineOnEdt(expectedIdentity, expectedModel, id, partnerId);
            return null;
        });
    }

    private void combineOnEdt(
            final String expectedIdentity,
            final Object expectedModel,
            final ParameterId id,
            final ParameterId partnerId) {
        Objects.requireNonNull(partnerId, "partnerId");
        if (id.equals(partnerId)) {
            throw new IllegalArgumentException("A parameter cannot be Combined with itself.");
        }
        requireAuthorization();
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        final Object source = sourceLookup.source(expectedModel, id);
        final Object partner = sourceLookup.source(expectedModel, partnerId);
        final Object group = parentGroup(source);
        if (parentGroup(partner) != group) {
            throw new IllegalStateException("Combined parameters must belong to the same Editor parameter group.");
        }
        final PairBinding current = pairBinding(source);
        if (current != null && current.contains(source, partner)) {
            return;
        }
        if (current != null || pairBinding(partner) != null) {
            throw new IllegalStateException("One of the parameters is already Combined with another parameter.");
        }
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterStructureLifecycleEvent.Operation.COMBINE_PARAMETERS,
                expectedIdentity,
                List.of(id, partnerId),
                Optional.empty(),
                Optional.empty(),
                "Parameter.combineWith",
                () -> edit(
                        expectedIdentity,
                        expectedModel,
                        group,
                        source,
                        partner,
                        () -> {
                            final List<Object> children = groupChildren(group);
                            final int sourceIndex = identityIndex(children, source);
                            final int partnerIndex = identityIndex(children, partner);
                            if (sourceIndex < 0 || partnerIndex < 0) {
                                throw unavailable("Editor Combined pair membership is unavailable.");
                            }
                            callSites
                                    .parameterGroupRemove()
                                    .invoke(
                                            group,
                                            callSites.parameterSourceGuid().invoke(partner));
                            callSites
                                    .parameterGroupAdd()
                                    .invoke(
                                            group,
                                            partner,
                                            Integer.valueOf(sourceIndex + 1 - (partnerIndex < sourceIndex ? 1 : 0)));
                            setCombined(source, true);
                            setCombined(partner, false);
                        },
                        () -> {
                            final PairBinding after = pairBinding(source);
                            return after != null && after.contains(source, partner);
                        }));
    }

    /**
     * Performs uncombine on the active editor adapter.
     *
     * @param expectedIdentity expected identity
     * @param expectedModel expected model
     * @param id id
     */
    public void uncombine(final String expectedIdentity, final Object expectedModel, final ParameterId id) {
        EditorHostThread.dispatch("Cubism parameter uncombine", () -> {
            uncombineOnEdt(expectedIdentity, expectedModel, id);
            return null;
        });
    }

    private void uncombineOnEdt(final String expectedIdentity, final Object expectedModel, final ParameterId id) {
        requireAuthorization();
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        final Object source = sourceLookup.source(expectedModel, id);
        final PairBinding pair = pairBinding(source);
        if (pair == null) {
            return;
        }
        final List<ParameterId> pairIds = List.of(sourceId(pair.first()), sourceId(pair.second()));
        lifecycleEvents.runVetoedVoidLifecycle(
                ParameterStructureLifecycleEvent.Operation.UNCOMBINE_PARAMETERS,
                expectedIdentity,
                pairIds,
                Optional.empty(),
                Optional.empty(),
                "Parameter.uncombine",
                () -> edit(
                        expectedIdentity,
                        expectedModel,
                        parentGroup(source),
                        pair.first(),
                        pair.second(),
                        () -> {
                            setCombined(pair.first(), false);
                            setCombined(pair.second(), false);
                        },
                        () -> pairBinding(source) == null));
    }

    private void edit(
            final String expectedIdentity,
            final Object expectedModel,
            final Object group,
            final Object firstSource,
            final Object secondSource,
            final Runnable mutation,
            final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism parameter combine write");
        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                .subject(expectedIdentity + ":parameter-group:" + Integer.toHexString(System.identityHashCode(group)))
                .refusalLabel("Parameter.combine/uncombine")
                // The group and both parameter sources move under one bracket: three native Undo
                // objects are admitted into the root edit before the pairing mutation runs.
                .admit((edit, transactionLabel) -> {
                    addUndo(edit, group);
                    addUndo(edit, firstSource);
                    addUndo(edit, secondSource);
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                refreshUi(app);
                                return null;
                            });
                    callSites.undoAddListener().invoke(edit, listener);
                })
                .mutate(mutation)
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.PARAMETER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
        // The coalesced palette requirement rebuilds the rows; the palette's operation view is a
        // separate member the shared refresh mapping does not reach yet (design C2 §7 Q3).
        refreshUi(app);
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
    }

    private void addUndo(final Object edit, final Object target) {
        final Object targetUndo = callSites.newSimpleUndoCreate().construct(ACTION_NAME, target, null);
        final Object accepted = callSites.undoAdd().invoke(edit, targetUndo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the Combined parameter Undo entry.");
        }
    }

    private void refreshUi(final Object app) {
        final Object mainFrame = callSites.appControllerMainFrame().invoke(app);
        final Object palette = callSites.mainFrameParameterPalette().invoke(mainFrame);
        final Object paletteView = callSites.parameterPaletteView().invoke(palette);
        final Object operation = callSites.parameterPaletteViewOperation().invoke(paletteView);
        callSites.parameterOperationRefresh().invoke(operation, Boolean.TRUE);
    }

    private void requireAuthorization() {
        if (!resolver.authorizesFeature(
                EditorParameterCombinedWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorParameterCombinedWriteSelectorContract.CAPABILITY_ID,
                EditorParameterCombinedWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Parameter Combined editing is unavailable without exact verified host evidence.");
        }
    }

    private Object parentGroup(final Object source) {
        final Object group = callSites.parameterSourceParentGroup().invoke(source);
        if (!callSites.parameterGroupClass().isInstance(group)) {
            throw unavailable("Editor parameter group is unavailable.");
        }
        return group;
    }

    private List<Object> groupChildren(final Object group) {
        final Object raw = callSites.parameterGroupChildren().invoke(group);
        if (!(raw instanceof List<?> children)) {
            throw unavailable("Editor parameter group children are unavailable.");
        }
        return List.copyOf(children);
    }

    private PairBinding pairBinding(final Object source) {
        final List<Object> children = groupChildren(parentGroup(source));
        final int index = identityIndex(children, source);
        if (index < 0) {
            throw unavailable("Editor parameter is absent from its parent group.");
        }
        if (combinedFlag(source)) {
            if (index + 1 >= children.size()
                    || !callSites.parameterSourceClass().isInstance(children.get(index + 1))) {
                throw unavailable("Editor Combined pair is structurally invalid.");
            }
            return new PairBinding(source, children.get(index + 1));
        }
        if (index > 0) {
            final Object previous = children.get(index - 1);
            if (callSites.parameterSourceClass().isInstance(previous) && combinedFlag(previous)) {
                return new PairBinding(previous, source);
            }
        }
        return null;
    }

    private ParameterId sourceId(final Object source) {
        final Object rawId = callSites.parameterSourceId().invoke(source);
        return new ParameterId(text(callSites.idValue().invoke(rawId)));
    }

    private boolean combinedFlag(final Object source) {
        final Object value = callSites.parameterSourceCombined().invoke(source);
        if (!(value instanceof Boolean combined)) {
            throw unavailable("Editor parameter combined flag is invalid.");
        }
        return combined;
    }

    private void setCombined(final Object source, final boolean combined) {
        callSites.parameterSourceSetCombined().invoke(source, Boolean.valueOf(combined));
    }

    private static int identityIndex(final List<Object> values, final Object expected) {
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) == expected) {
                return index;
            }
        }
        return -1;
    }

    private static String text(final Object value) {
        if (!(value instanceof String text) || text.isBlank()) {
            throw unavailable("Editor parameter identity is invalid.");
        }
        return text;
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    /** Looks up a native parameter source on the active editor adapter. */
    @FunctionalInterface
    public interface ParameterSourceLookup {
        /**
         * Performs source on the active editor adapter.
         *
         * @param model model
         * @param id id
         * @return source result
         */
        Object source(Object model, ParameterId id);
    }

    private record PairBinding(Object first, Object second) {
        private boolean contains(final Object left, final Object right) {
            return (first == left && second == right) || (first == right && second == left);
        }
    }
}
