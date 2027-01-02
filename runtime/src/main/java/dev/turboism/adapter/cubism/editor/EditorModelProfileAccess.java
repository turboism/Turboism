package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorModelProfileSelectorContract;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.ModelProfile;
import java.util.EnumSet;
import java.util.Objects;

/** Exact, generation-bound Editor projection for model name writes, model profile reads, and canvas metrics. */
final class EditorModelProfileAccess implements AutoCloseable {

    private static final String OPERATION_ID = "cubism.model.set-name";
    private static final String ACTION_NAME = "Turboism: Set Model Name";

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;

    EditorModelProfileAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, authoringWriter, null);
    }

    EditorModelProfileAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final GeneratedEditorCoreCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
    }

    void setName(final String identity, final Object source, final Object model, final String name) {
        EditorHostThread.dispatch("Cubism model name write", () -> {
            setNameOnEdt(identity, source, model, name);
            return null;
        });
    }

    private void setNameOnEdt(final String identity, final Object source, final Object model, final String name) {
        EditorHostThread.requireHostThread("Cubism model name write");
        Objects.requireNonNull(name, "name");
        if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
        if (!resolver.authorizesFeature(
                EditorModelProfileSelectorContract.ADAPTER_SLICE_ID,
                EditorModelProfileSelectorContract.NAME_WRITE_CAPABILITY_ID,
                EditorModelProfileSelectorContract.NAME_WRITE_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Model-name writing is unavailable without exact verified host evidence.");
        }
        modelGuard.requireCurrent(identity, model);
        final Object current = callSites.modelSourceName().invoke(source);
        if (current instanceof String existing && existing.equals(name)) return;
        final Object app = callSites.appControllerInstance().invokeStatic();
        final String beforeName = current instanceof String text ? text : null;
        final EditorAuthoringWrite.Builder write = EditorAuthoringWrite.of(OPERATION_ID, ACTION_NAME)
                .subject(identity + ":model:name")
                .refusalLabel("Model.setName")
                .admit((edit, transactionLabel) -> {
                    final Object undo = callSites.newSimpleUndoCreate().construct(ACTION_NAME, source, null);
                    final Object accepted = callSites.undoAdd().invoke(edit, undo, Boolean.TRUE);
                    if (!(accepted instanceof Boolean admitted) || !admitted) {
                        throw new IllegalStateException("Cubism rejected the model-name Undo entry.");
                    }
                    final Object listener =
                            resolver.createFunctionalProxy("cubism.editor-model.undo-listener.class", ignored -> {
                                callSites.modelSourceUpdateInstances().invoke(source);
                                refresh(app);
                                return null;
                            });
                    callSites.undoAddListener().invoke(undo, listener);
                })
                .mutate(() -> callSites.modelSourceSetName().invoke(source, name))
                .verifyApplied(() -> name.equals(callSites.modelSourceName().invoke(source)))
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY));
        if (beforeName != null) {
            write.compensate(() -> callSites.modelSourceSetName().invoke(source, beforeName))
                    .restored(
                            () -> beforeName.equals(callSites.modelSourceName().invoke(source)));
        }
        authoringWriter.apply(write.build());
        modelGuard.requireCurrent(identity, model);
    }

    ModelProfile profile(final String identity, final Object source, final Object model) {
        requireProfileAuthorization();
        modelGuard.requireCurrent(identity, model);
        final Object info = callSites.modelSourceModelInfo().invoke(source);
        if (!callSites.modelInfoClass().isInstance(info)) {
            throw new IllegalStateException("Editor model info is unavailable.");
        }
        final Object origin = callSites.modelInfoOrigin().invoke(info);
        if (!callSites.pointClass().isInstance(origin)) {
            throw new IllegalStateException("Editor model origin is unavailable.");
        }
        final Object rawX = callSites.pointX().invoke(origin);
        final Object rawY = callSites.pointY().invoke(origin);
        final Object rawPpu = callSites.modelInfoPixelsPerUnit().invoke(info);
        if (!(rawX instanceof Integer x)
                || !(rawY instanceof Integer y)
                || !(rawPpu instanceof Float ppu)
                || !Float.isFinite(ppu)) {
            throw new IllegalStateException("Editor model profile metrics are invalid.");
        }
        return new EditorProfile(x.floatValue(), y.floatValue(), ppu);
    }

    Canvas canvas(final String identity, final Object source, final Object model) {
        requireProfileAuthorization();
        modelGuard.requireCurrent(identity, model);
        final Object info = callSites.modelSourceModelInfo().invoke(source);
        if (!callSites.modelInfoClass().isInstance(info)) {
            throw new IllegalStateException("Editor model info is unavailable.");
        }
        final Object origin = callSites.modelInfoOrigin().invoke(info);
        if (!callSites.pointClass().isInstance(origin)) {
            throw new IllegalStateException("Editor model origin is unavailable.");
        }
        final Object canvas = callSites.modelSourceCanvas().invoke(source);
        if (!callSites.imageCanvasClass().isInstance(canvas)) {
            throw new IllegalStateException("Editor model canvas is unavailable.");
        }
        final Object rawX = callSites.pointX().invoke(origin);
        final Object rawY = callSites.pointY().invoke(origin);
        final Object rawPpu = callSites.modelInfoPixelsPerUnit().invoke(info);
        final Object rawWidth = callSites.imageCanvasWidth().invoke(canvas);
        final Object rawHeight = callSites.imageCanvasHeight().invoke(canvas);
        if (!(rawX instanceof Integer x)
                || !(rawY instanceof Integer y)
                || !(rawPpu instanceof Float ppu)
                || !Float.isFinite(ppu)
                || !(rawWidth instanceof Integer width)
                || !(rawHeight instanceof Integer height)) {
            throw new IllegalStateException("Editor model canvas metrics are invalid.");
        }
        return new EditorCanvas(width, height, x.floatValue(), y.floatValue(), ppu);
    }

    private void requireProfileAuthorization() {
        if (!resolver.authorizesFeature(
                EditorModelProfileSelectorContract.ADAPTER_SLICE_ID,
                EditorModelProfileSelectorContract.PROFILE_READ_CAPABILITY_ID,
                EditorModelProfileSelectorContract.PROFILE_READ_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Model profile reading is unavailable without exact verified host evidence.");
        }
    }

    private void refresh(final Object app) {
        final Object completePack = callSites.appControllerCompletePack().invoke(app);
        callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
        callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    private record EditorProfile(float originXPixels, float originYPixels, float pixelsPerUnit)
            implements ModelProfile {
        @Override
        public float pixelsPerUnit() {
            return pixelsPerUnit;
        }

        @Override
        public float originXPixels() {
            return originXPixels;
        }

        @Override
        public float originYPixels() {
            return originYPixels;
        }
    }

    private record EditorCanvas(
            float widthPixels, float heightPixels, float originXPixels, float originYPixels, float pixelsPerUnit)
            implements Canvas {
        @Override
        public float widthPixels() {
            return widthPixels;
        }

        @Override
        public float heightPixels() {
            return heightPixels;
        }

        @Override
        public float originXPixels() {
            return originXPixels;
        }

        @Override
        public float originYPixels() {
            return originYPixels;
        }

        @Override
        public float pixelsPerUnit() {
            return pixelsPerUnit;
        }
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
