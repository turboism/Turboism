package dev.turboism.adapter.cubism.editor.model;

import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.CMO3_SUFFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.CapturedThumbnailSnapshot;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.PNG_SUFFIX;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.createStagedSiblingFile;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.deleteQuietly;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.encodeAndWriteThumbnail;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.finalizeExportedBundle;
import static dev.turboism.adapter.cubism.editor.model.ModelTemplateFileSupport.moveAtomicallyWithFallback;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.BUSY;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.EXPORT_REFUSAL_LABEL;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.HOST_FAILURE;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.IS_EDITING;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.RENDER_DEFAULT_MASK;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.UNAVAILABLE;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.call;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.invoke;
import static dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge.invokeOnEdt;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.SwingUtilities;

/**
 * Package-private export pipeline and thumbnail capture helpers for {@link NativeModelTemplateBridge}.
 * Off-EDT callers run staging, lossless PNG encoding, metadata JSON generation, and atomic target
 * replacement outside the Swing EDT while bracketing host model save and thumbnail snapshot capture
 * inside a short EDT transaction.
 */
final class NativeModelTemplateExporter {

    private NativeModelTemplateExporter() {}

    static void exportTemplate(
            final NativeModelTemplateBridge bridge, final NativeModelTemplateBridge.ExportTarget target) {
        if (SwingUtilities.isEventDispatchThread()) {
            exportTemplateOnEdt(bridge, target);
            return;
        }
        exportTemplateOffEdt(bridge, target);
    }

    private static void exportTemplateOnEdt(
            final NativeModelTemplateBridge bridge, final NativeModelTemplateBridge.ExportTarget target) {
        bridge.requireNoAmbientTransaction(EXPORT_REFUSAL_LABEL);
        final NativeModelTemplateBridge.ExportHostContext ctx;
        try {
            ctx = bridge.exportHostContext();
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
        final boolean editing;
        try {
            editing = Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING));
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        }
        if (editing) {
            throw new IllegalStateException(BUSY);
        }
        Path stagedModel = null;
        Path stagedThumbnail = null;
        try {
            stagedModel = createStagedSiblingFile(target.modelFile(), CMO3_SUFFIX);
            saveModelFile(ctx.saveModelMethod(), ctx.source(), stagedModel);
            if (target.bundleScoped()) {
                stagedThumbnail = createStagedSiblingFile(target.thumbnailFile(), PNG_SUFFIX);
                final boolean hasThumbnail = writeRenderedThumbnail(ctx.handles(), ctx.source(), stagedThumbnail);
                finalizeExportedBundle(target, stagedModel, stagedThumbnail, hasThumbnail);
                stagedModel = null;
                stagedThumbnail = null;
            } else {
                moveAtomicallyWithFallback(stagedModel, target.modelFile());
                stagedModel = null;
            }
        } catch (IOException failure) {
            throw new UncheckedIOException(HOST_FAILURE, failure);
        } finally {
            deleteQuietly(stagedModel);
            deleteQuietly(stagedThumbnail);
        }
    }

    private static void exportTemplateOffEdt(
            final NativeModelTemplateBridge bridge, final NativeModelTemplateBridge.ExportTarget target) {
        Path stagedModel = null;
        Path stagedThumbnail = null;
        try {
            stagedModel = createStagedSiblingFile(target.modelFile(), CMO3_SUFFIX);
            final Path stagedModelPath = stagedModel;
            final CapturedThumbnailSnapshot capturedThumbnail = invokeOnEdt(() -> {
                bridge.requireNoAmbientTransaction(EXPORT_REFUSAL_LABEL);
                final NativeModelTemplateBridge.ExportHostContext ctx = bridge.exportHostContext();
                if (Boolean.TRUE.equals(call(ctx.mode(), IS_EDITING))) {
                    throw new IllegalStateException(BUSY);
                }
                saveModelFile(ctx.saveModelMethod(), ctx.source(), stagedModelPath);
                return target.bundleScoped() ? captureThumbnailSnapshot(ctx.handles(), ctx.source()) : null;
            });
            if (target.bundleScoped()) {
                stagedThumbnail = createStagedSiblingFile(target.thumbnailFile(), PNG_SUFFIX);
                final boolean hasThumbnail = encodeAndWriteThumbnail(capturedThumbnail, stagedThumbnail);
                finalizeExportedBundle(target, stagedModel, stagedThumbnail, hasThumbnail);
                stagedModel = null;
                stagedThumbnail = null;
            } else {
                moveAtomicallyWithFallback(stagedModel, target.modelFile());
                stagedModel = null;
            }
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new UnsupportedOperationException(UNAVAILABLE, failure);
        } catch (IOException failure) {
            throw new UncheckedIOException(HOST_FAILURE, failure);
        } finally {
            deleteQuietly(stagedModel);
            deleteQuietly(stagedThumbnail);
        }
    }

    static void saveModelFile(final Method saveModel, final Object source, final Path modelFile) throws IOException {
        final Object saved;
        try {
            saved = invoke(saveModel, source, modelFile.toFile(), false);
        } catch (InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof IOException io) {
                throw io;
            }
            throw new IOException(HOST_FAILURE, cause != null ? cause : failure);
        } catch (ReflectiveOperationException | RuntimeException failure) {
            throw new IOException(HOST_FAILURE, failure);
        }
        if (Boolean.FALSE.equals(saved)) {
            throw new IOException("CModelSource.saveModel returned false");
        }
        if ((saveModel.getReturnType() == boolean.class || saveModel.getReturnType() == Boolean.class)
                && !Boolean.TRUE.equals(saved)) {
            throw new IOException("CModelSource.saveModel did not return true");
        }
        if (!Files.isRegularFile(modelFile) || Files.size(modelFile) <= 0L) {
            throw new IOException("Model template save did not produce a non-empty .cmo3 file");
        }
    }

    static CapturedThumbnailSnapshot captureThumbnailSnapshot(
            final NativeModelTemplateBridge.LoaderHandles handles, final Object modelSource) {
        try {
            final Method renderDefault = handles.renderDefaultMethod(modelSource.getClass());
            if (renderDefault == null) {
                return null;
            }
            final Object writableImage =
                    invoke(renderDefault, null, modelSource, 0, 0, null, null, null, RENDER_DEFAULT_MASK, null);
            if (writableImage == null) {
                return null;
            }
            final Method getJImage = handles.getJImageMethod(writableImage.getClass());
            if (getJImage != null) {
                try {
                    final Object image = invoke(getJImage, writableImage);
                    if (image instanceof BufferedImage buffered) {
                        return new CapturedThumbnailSnapshot(buffered, null);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Fall back to CWritableImage.writeImageAsPng below.
                }
            }
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            final Method writePng = handles.writePngMethod(writableImage.getClass());
            invoke(writePng, writableImage, buffer);
            final byte[] bytes = buffer.toByteArray();
            return bytes.length == 0 ? null : new CapturedThumbnailSnapshot(null, bytes);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }

    static boolean writeRenderedThumbnail(
            final NativeModelTemplateBridge.LoaderHandles handles, final Object modelSource, final Path targetPng) {
        return ModelTemplateFileSupport.writeThumbnailBytes(targetPng, renderThumbnailPngBytes(handles, modelSource));
    }

    static byte[] renderThumbnailPngBytes(
            final NativeModelTemplateBridge.LoaderHandles handles, final Object modelSource) {
        try {
            final Method renderDefault = handles.renderDefaultMethod(modelSource.getClass());
            if (renderDefault == null) {
                return null;
            }
            final Object writableImage =
                    invoke(renderDefault, null, modelSource, 0, 0, null, null, null, RENDER_DEFAULT_MASK, null);
            if (writableImage == null) {
                return null;
            }
            final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            final Method writePng = handles.writePngMethod(writableImage.getClass());
            invoke(writePng, writableImage, buffer);
            final byte[] bytes = buffer.toByteArray();
            return bytes.length == 0 ? null : bytes;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
