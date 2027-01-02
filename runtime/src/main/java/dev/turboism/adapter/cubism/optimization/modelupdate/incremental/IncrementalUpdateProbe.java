package dev.turboism.adapter.cubism.optimization.modelupdate.incremental;

import dev.turboism.adapter.cubism.optimization.modelupdate.DrawableFormDigest;
import dev.turboism.adapter.cubism.optimization.modelupdate.ModelUpdateBridgeSupport;
import dev.turboism.core.io.Sha256;
import java.lang.invoke.MethodHandle;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.util.List;

/**
 * Probe-mode input fingerprinting and mismatch recording for {@link IncrementalUpdateBridge}.
 */
final class IncrementalUpdateProbe {
    private static final int TAG_ABSENT_PARAMETER_SET = -1;
    private static final int TAG_ABSENT_PARAMETER = -1;
    private static final int TAG_INVALID_PARAMETERS = -2;
    private static final int TAG_EDITING_TRUE = 1;
    private static final int TAG_EDITING_FALSE = 0;
    private static final long ABSENT_DOCUMENT_TIMESTAMP = Long.MIN_VALUE;

    private IncrementalUpdateProbe() {}

    static byte[] inputsVersion(
            final Object model,
            final Object ctx,
            final Class<?> modelingDocumentType,
            final Class<?> editModeType,
            final MethodHandle getParameterSet,
            final MethodHandle getUpdateVersion,
            final MethodHandle getParameters,
            final MethodHandle paramValue,
            final MethodHandle getDoc,
            final MethodHandle getLastModifiedTime,
            final MethodHandle getCurrentEditMode,
            final MethodHandle isEditModeEditing)
            throws Throwable {
        final MessageDigest md = Sha256.digest();
        final ByteBuffer buffer = DrawableFormDigest.newBuffer();
        final Object parameterSet = (Object) getParameterSet.invokeExact(model);
        if (parameterSet == null) {
            DrawableFormDigest.putInt(md, buffer, TAG_ABSENT_PARAMETER_SET);
        } else {
            DrawableFormDigest.putInt(md, buffer, (int) getUpdateVersion.invokeExact(parameterSet));
            final Object parameters = (Object) getParameters.invokeExact(parameterSet);
            if (parameters instanceof List) {
                DrawableFormDigest.putInt(md, buffer, ((List<?>) parameters).size());
                for (final Object parameter : (List<?>) parameters) {
                    DrawableFormDigest.putInt(
                            md,
                            buffer,
                            parameter == null
                                    ? TAG_ABSENT_PARAMETER
                                    : Float.floatToRawIntBits((float) paramValue.invokeExact(parameter)));
                }
            } else {
                DrawableFormDigest.putInt(md, buffer, TAG_INVALID_PARAMETERS);
            }
        }
        Object document = ctx == null ? null : (Object) getDoc.invokeExact(ctx);
        if (!modelingDocumentType.isInstance(document)) document = null;
        DrawableFormDigest.putLong(
                md,
                buffer,
                document == null ? ABSENT_DOCUMENT_TIMESTAMP : (long) getLastModifiedTime.invokeExact(document));
        final Object editMode = ctx == null ? null : (Object) getCurrentEditMode.invokeExact(ctx);
        final boolean editing = editMode != null
                && editModeType.isInstance(editMode)
                && (boolean) isEditModeEditing.invokeExact(editMode);
        DrawableFormDigest.putInt(md, buffer, editing ? TAG_EDITING_TRUE : TAG_EDITING_FALSE);
        return DrawableFormDigest.finish(md, buffer);
    }

    static void writeProbe(
            final String resultProperty,
            final String targetVersion,
            final byte[] post,
            final Throwable failure,
            final Runnable onFailure) {
        ModelUpdateBridgeSupport.appendProbeLine(
                resultProperty,
                () -> {
                    final StringBuilder json = new StringBuilder(256).append('{');
                    json.append("\"target\":\"").append(targetVersion).append('\"');
                    ModelUpdateBridgeSupport.appendPostAndError(json, post, failure);
                    return json.append("}\n");
                },
                onFailure);
    }
}
