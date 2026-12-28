package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockWriteSelectorContract;
import java.util.EnumSet;
import java.util.Objects;

/** Verified Editor-native default-keyform lock access. */
public final class EditorDefaultKeyformLockAccess implements AutoCloseable {

    private static final String OPERATION_ID = "cubism.model.set-default-keyform-locked";
    private static final String ACTION_NAME = "Turboism: Set Default Keyform Lock";

    private final VerifiedMemberResolver resolver;
    private final EditorObjectCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;

    /**
     * Creates a new editor default keyform lock access instance.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringWriter authoring writer
     */
    public EditorDefaultKeyformLockAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, authoringWriter, null);
    }

    /**
     * Creates a new editor default keyform lock access instance sharing an existing call-site bundle.
     *
     * @param resolver resolver
     * @param modelGuard model guard
     * @param authoringWriter authoring writer
     * @param sharedCallSites optional shared call-site bundle owned by the caller
     */
    public EditorDefaultKeyformLockAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final EditorObjectCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorObjectCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }

    /**
     * Performs locked on the active editor adapter.
     *
     * @param expectedIdentity expected identity
     * @param source source
     * @param expectedModel expected model
     * @return locked result
     */
    public boolean locked(final String expectedIdentity, final Object source, final Object expectedModel) {
        requireReadAuthorization();
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        return locked(source);
    }

    /**
     * Performs is default keyform locked fail closed on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     * @return is default keyform locked fail closed result
     */
    public static boolean isDefaultKeyformLockedFailClosed(
            final VerifiedMemberResolver resolver, final Object modelSource) {
        if (modelSource == null
                || !resolver.authorizesFeature(
                        EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                        java.util.Set.of("cubism.editor-model.model-source.default-keyform-locked"))) {
            return true;
        }
        try {
            final Object value = EditorObjectCallSites.withHandles(
                    resolver, h -> h.invoke("cubism.editor-model.model-source.default-keyform-locked", modelSource));
            return !(value instanceof Boolean locked) || locked;
        } catch (final RuntimeException ignored) {
            return true;
        }
    }

    /**
     * Performs require default keyform unlocked on the active editor adapter.
     *
     * @param resolver resolver
     * @param modelSource model source
     */
    public static void requireDefaultKeyformUnlocked(final VerifiedMemberResolver resolver, final Object modelSource) {
        if (isDefaultKeyformLockedFailClosed(resolver, modelSource)) {
            throw new IllegalStateException("Default keyform is locked");
        }
    }

    /**
     * Performs set locked on the active editor adapter.
     *
     * @param expectedIdentity expected identity
     * @param source source
     * @param expectedModel expected model
     * @param locked locked
     */
    public void setLocked(
            final String expectedIdentity, final Object source, final Object expectedModel, final boolean locked) {
        EditorHostThread.dispatch("Cubism default-keyform lock write", () -> {
            setLockedOnEdt(expectedIdentity, source, expectedModel, locked);
            return null;
        });
    }

    private void setLockedOnEdt(
            final String expectedIdentity, final Object source, final Object expectedModel, final boolean locked) {
        EditorHostThread.requireHostThread("Cubism default-keyform lock write");
        requireWriteAuthorization();
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
        if (locked(source) == locked) {
            return;
        }

        final Object app = callSites.invokeStatic("cubism.editor-model.app-controller.instance");
        final boolean before = locked(source);
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                .subject(expectedIdentity + ":model:default-keyform-locked")
                .refusalLabel("Model.setDefaultKeyformLocked")
                .admit((edit, transactionLabel) -> addUndo(edit, source, before, locked, app))
                .mutate(() -> setLocked(source, locked))
                .verifyApplied(() -> locked(source) == locked)
                .compensate(() -> setLocked(source, before))
                .restored(() -> locked(source) == before)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.PARAMETER_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
        // The coalesced palette requirement rebuilds the rows; the palette's operation view is a
        // separate member the shared refresh mapping does not reach yet (design C2 §7 Q3).
        refreshPaletteOperation(app);
        modelGuard.requireCurrent(expectedIdentity, expectedModel);
    }

    private boolean locked(final Object source) {
        final Object value = callSites.invoke("cubism.editor-model.model-source.default-keyform-locked", source);
        if (!(value instanceof Boolean locked)) {
            throw unavailable("Editor default-keyform lock state is unavailable.");
        }
        return locked;
    }

    private void addUndo(
            final Object edit, final Object source, final boolean before, final boolean after, final Object app) {
        final String factoryAlias = "cubism.editor-model.undo.local-simple-factory-create";
        final Object redo = resolver.createFunctionalArgumentProxy(factoryAlias, 2, ignored -> {
            setLocked(source, after);
            return null;
        });
        final Object undo = resolver.createFunctionalArgumentProxy(factoryAlias, 3, ignored -> {
            setLocked(source, before);
            return null;
        });
        final Object updated = resolver.createFunctionalArgumentProxy(factoryAlias, 4, ignored -> {
            refreshUi(app);
            return null;
        });
        final Object factory = callSites.readStaticField("cubism.editor-model.undo.local-simple-factory-instance");
        final Object valueUndo =
                callSites.invoke(factoryAlias, factory, ACTION_NAME, Boolean.FALSE, redo, undo, updated);
        final Object accepted = callSites.invoke("cubism.editor-model.undo.add", edit, valueUndo, Boolean.TRUE);
        if (!(accepted instanceof Boolean value) || !value) {
            throw new IllegalStateException("Cubism rejected the default-keyform lock Undo entry.");
        }
    }

    private void setLocked(final Object source, final boolean locked) {
        callSites.invoke(
                "cubism.editor-model.model-source.set-default-keyform-locked", source, Boolean.valueOf(locked));
    }

    /** Undo/redo notification: the envelope updated the parameter palette and repainted the canvas. */
    private void refreshUi(final Object app) {
        final Object completePack = callSites.invoke("cubism.editor-model.app-controller.complete-pack", app);
        callSites.invoke("cubism.editor-model.complete-pack.update-parameter", completePack, Boolean.TRUE);
        callSites.invoke("cubism.editor-model.complete-pack.repaint-canvas", completePack, Boolean.TRUE);
        refreshPaletteOperation(app);
    }

    private void refreshPaletteOperation(final Object app) {
        final Object mainFrame = callSites.invoke("cubism.editor-model.app-controller.main-frame", app);
        final Object palette = callSites.invoke("cubism.editor-model.main-frame.parameter-palette", mainFrame);
        final Object paletteView = callSites.invoke("cubism.editor-model.parameter-palette.view", palette);
        final Object operation = callSites.invoke("cubism.editor-model.parameter-palette-view.operation", paletteView);
        callSites.invoke("cubism.editor-model.parameter-operation.refresh", operation, Boolean.TRUE);
    }

    private void requireReadAuthorization() {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                EditorDefaultKeyformLockReadSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Default-keyform lock access is unavailable without exact verified host evidence.");
        }
    }

    private void requireWriteAuthorization() {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockWriteSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockWriteSelectorContract.CAPABILITY_ID,
                EditorDefaultKeyformLockWriteSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Default-keyform lock editing is unavailable without exact verified host evidence.");
        }
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }
}
