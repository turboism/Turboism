package dev.turboism.adapter.cubism;

import dev.turboism.adapter.cubism.optimization.WeakIdentityMap;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import java.io.File;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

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
    private static final MethodType ZERO_ARG_OBJECT = MethodType.methodType(Object.class, Object.class);
    private static final MethodHandle MISSING_METHOD =
            MethodHandles.dropArguments(MethodHandles.constant(Object.class, null), 0, Object.class);

    private static final ReflectCaches.PerClassCache<MethodHandle> GET_FILE_HANDLES =
            ReflectCaches.perClass(type -> resolveNoArgHandle(type, GET_FILE_METHOD));

    private static final ReflectCaches.PerClassCache<MethodHandle> GET_DOCUMENT_HANDLES =
            ReflectCaches.perClass(type -> resolveNoArgHandle(type, GET_DOCUMENT_METHOD));

    private static final WeakIdentityMap<Object, CachedDocumentIdentity> DOCUMENT_IDENTITY_CACHE =
            new WeakIdentityMap<>();

    private record CachedDocumentIdentity(
            String rawGuid, File documentFile, int identityAnchorHash, String scopedKey) {}

    private CubismModelIdentity() {}

    /**
     * Derives the scoped model identity from a live Cubism document, its model source, and its
     * raw model GUID.
     *
     * <p>When {@code document} does not expose a {@code getFile()} method (for example in
     * synthetic unit-test doubles), the raw GUID is returned unchanged.</p>
     *
     * @param document the document
     * @param modelSource the model source
     * @param rawGuid the raw guid
     * @return the resolved for document
     */
    public static String resolveForDocument(final Object document, final Object modelSource, final String rawGuid) {
        if (rawGuid == null || rawGuid.isBlank()) {
            return "";
        }
        if (document == null) {
            return rawGuid;
        }
        final MethodHandle getFile = GET_FILE_HANDLES.get(document.getClass());
        if (getFile == MISSING_METHOD) {
            return rawGuid;
        }
        final File documentFile = invokeFileHandle(getFile, document);
        final Object identityAnchor = modelSource != null ? modelSource : document;
        final int anchorHash = System.identityHashCode(identityAnchor);
        final CachedDocumentIdentity cached = DOCUMENT_IDENTITY_CACHE.get(document);
        if (cached != null
                && cached.identityAnchorHash() == anchorHash
                && cached.rawGuid().equals(rawGuid)
                && Objects.equals(cached.documentFile(), documentFile)) {
            return cached.scopedKey();
        }
        final String resolved = scopedKey(rawGuid, documentFile, identityAnchor);
        DOCUMENT_IDENTITY_CACHE.put(document, new CachedDocumentIdentity(rawGuid, documentFile, anchorHash, resolved));
        return resolved;
    }

    /**
     * Derives the scoped model identity from a live {@code CModelSource} by resolving its owning
     * document via {@code getDocument()}.
     *
     * @param modelSource the model source
     * @param rawGuid the raw guid
     * @return the resolved for model source
     */
    public static String resolveForModelSource(final Object modelSource, final String rawGuid) {
        if (rawGuid == null || rawGuid.isBlank()) {
            return "";
        }
        if (modelSource == null) {
            return rawGuid;
        }
        final MethodHandle getDocument = GET_DOCUMENT_HANDLES.get(modelSource.getClass());
        if (getDocument == MISSING_METHOD) {
            return rawGuid;
        }
        final Object document = invokeObjectHandle(getDocument, modelSource);
        return resolveForDocument(document, modelSource, rawGuid);
    }

    /**
     * Formats the collision-free model identity key from explicit components.
     *
     * @param rawGuid the raw guid
     * @param documentFile the document file
     * @param identityAnchor the identity anchor
     * @return the scoped key
     */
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

    /**
     * Returns {@code true} when {@code modelId} was minted for an unsaved document.
     *
     * @param modelId the model id
     * @return {@code true} if is unsaved
     */
    public static boolean isUnsaved(final String modelId) {
        return modelId != null && modelId.contains(SCOPE_SEPARATOR + UNSAVED_PREFIX);
    }

    /** Returns the number of live cached document identity entries after expunging collected keys. */
    static int documentCacheSizeForTest() {
        return DOCUMENT_IDENTITY_CACHE.size();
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

    private static MethodHandle resolveNoArgHandle(final Class<?> type, final String name) {
        final Method method = HostHandleBinder.optionalPublicMethod(type, name);
        if (method == null || Modifier.isStatic(method.getModifiers()) || method.getReturnType() == void.class) {
            return MISSING_METHOD;
        }
        try {
            return HostHandles.virtual(method, ZERO_ARG_OBJECT);
        } catch (final HostHandles.HostMemberRefused | RuntimeException ignored) {
            return MISSING_METHOD;
        }
    }

    private static File invokeFileHandle(final MethodHandle handle, final Object target) {
        final Object result = invokeObjectHandle(handle, target);
        return result instanceof File file ? file : null;
    }

    private static Object invokeObjectHandle(final MethodHandle handle, final Object target) {
        try {
            return handle.invokeExact(target);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }
}
