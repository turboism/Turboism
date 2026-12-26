package dev.turboism.adapter.cubism;

import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.ReflectAccess;
import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Resolves a collision-free, restart-stable model identity for Cubism modeling documents.
 *
 * <p>Cubism preserves {@code CModelSource.getGuid()} when a user copies or saves a template
 * {@code .cmo3} under a new file name. Combining the model GUID with a hash of the normalized
 * document file path isolates concurrent and persisted state across models derived from the same
 * template without exposing raw filesystem paths.</p>
 */
public final class CubismModelIdentity {

    private static final String SCOPE_SEPARATOR = "@";
    private static final String UNSAVED_PREFIX = "unsaved-";
    private static final int PATH_HASH_HEX_LENGTH = 16;
    private static final String GET_FILE_METHOD = "getFile";
    private static final String GET_DOCUMENT_METHOD = "getDocument";
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    private CubismModelIdentity() {}

    /**
     * Derives the scoped model identity from a live Cubism document, its model source, and its
     * raw model GUID.
     *
     * <p>When {@code document} does not expose a {@code getFile()} method (for example in
     * synthetic unit-test doubles), the raw GUID is returned unchanged.</p>
     */
    public static String resolveForDocument(final Object document, final Object modelSource, final String rawGuid) {
        if (rawGuid == null || rawGuid.isBlank()) {
            return "";
        }
        if (document == null) {
            return rawGuid;
        }
        final Method getFile = findNoArgMethod(document.getClass(), GET_FILE_METHOD);
        if (getFile == null) {
            return rawGuid;
        }
        final File documentFile = invokeFileMethod(getFile, document);
        return scopedKey(rawGuid, documentFile, modelSource != null ? modelSource : document);
    }

    /**
     * Derives the scoped model identity from a live {@code CModelSource} by resolving its owning
     * document via {@code getDocument()}.
     */
    public static String resolveForModelSource(final Object modelSource, final String rawGuid) {
        if (rawGuid == null || rawGuid.isBlank()) {
            return "";
        }
        if (modelSource == null) {
            return rawGuid;
        }
        final Method getDocument = findNoArgMethod(modelSource.getClass(), GET_DOCUMENT_METHOD);
        if (getDocument == null) {
            return rawGuid;
        }
        final Object document = invokeObjectMethod(getDocument, modelSource);
        return resolveForDocument(document, modelSource, rawGuid);
    }

    /** Formats the collision-free model identity key from explicit components. */
    public static String scopedKey(final String rawGuid, final File documentFile, final Object identityAnchor) {
        if (rawGuid == null || rawGuid.isBlank()) {
            return "";
        }
        if (documentFile != null) {
            final String normalized = normalizePath(documentFile);
            if (!normalized.isBlank()) {
                final String digest = Sha256.hex(normalized.getBytes(StandardCharsets.UTF_8));
                return rawGuid + SCOPE_SEPARATOR + digest.substring(0, PATH_HASH_HEX_LENGTH);
            }
        }
        if (identityAnchor != null) {
            return rawGuid
                    + SCOPE_SEPARATOR
                    + UNSAVED_PREFIX
                    + Integer.toUnsignedString(System.identityHashCode(identityAnchor), 16);
        }
        return rawGuid;
    }

    /** Returns {@code true} when {@code modelId} was minted for an unsaved document. */
    public static boolean isUnsaved(final String modelId) {
        return modelId != null && modelId.contains(SCOPE_SEPARATOR + UNSAVED_PREFIX);
    }

    private static String normalizePath(final File file) {
        try {
            final Path path = file.toPath().toAbsolutePath().normalize();
            final String slashPath = path.toString().replace('\\', '/');
            return WINDOWS ? slashPath.toLowerCase(Locale.ROOT) : slashPath;
        } catch (final RuntimeException ignored) {
            final String raw = file.getAbsolutePath().replace('\\', '/');
            return WINDOWS ? raw.toLowerCase(Locale.ROOT) : raw;
        }
    }

    private static Method findNoArgMethod(final Class<?> type, final String name) {
        try {
            return ReflectAccess.publicMethod(type, name);
        } catch (final NoSuchMethodException ignored) {
            return null;
        }
    }

    private static File invokeFileMethod(final Method method, final Object target) {
        final Object result = invokeObjectMethod(method, target);
        return result instanceof File file ? file : null;
    }

    private static Object invokeObjectMethod(final Method method, final Object target) {
        try {
            return method.invoke(target);
        } catch (final ReflectiveOperationException | RuntimeException ignored) {
            return null;
        }
    }
}
