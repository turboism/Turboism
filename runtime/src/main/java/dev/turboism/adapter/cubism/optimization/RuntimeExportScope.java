package dev.turboism.adapter.cubism.optimization;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Eliminates redundant PNG round-trips and 2nd model setups during runtime-export cloning.
 *
 * <p>Scoped strictly around the export model serializer-deserializer clone via ThreadLocal tokens so
 * normal project save, auto-backup, and copy-paste serialization paths keep stock ZIP behavior.</p>
 */
public final class RuntimeExportScope {

    /** XML attribute key storing opaque resource tokens inside the transient export clone archive. */
    public static final String IMAGE_RESOURCE_TOKEN_ATTR = "turboismExportToken";

    /** XML attribute key storing opaque writable-image tokens inside the export clone archive. */
    public static final String WRITABLE_IMAGE_TOKEN_ATTR = "turboismWritableToken";

    private static final String TABLE = "runtime-export-scope";
    private static final String EXTENDED_INTERP_EXT_SIMPLE = "CExtendedInterpolationExtension";
    private static final String FLOAT_TOKEN_PREFIX = "@t";
    private static final String INT_TOKEN_PREFIX = "@i";
    private static final String DOUBLE_TOKEN_PREFIX = "@d";
    private static final String BOOLEAN_TOKEN_PREFIX = "@b";
    private static final char TOKEN_PREFIX_CHAR = '@';
    private static final char FLOAT_TOKEN_KIND = 't';
    private static final char INT_TOKEN_KIND = 'i';
    private static final char DOUBLE_TOKEN_KIND = 'd';
    private static final char BOOLEAN_TOKEN_KIND = 'b';
    private static final int TOKEN_PREFIX_LEN = 2;
    private static final int RADIX_TEN = 10;
    private static final byte[] FAST_CLONE_MARKER = new byte[0];

    private static final ThreadLocal<ScopeState> ACTIVE_SCOPE = new ThreadLocal<>();
    private static final ThreadLocal<Object> PENDING_ATLAS = new ThreadLocal<>();
    private static final ThreadLocal<int[]> THROWAWAY_EDIT_DEPTH = new ThreadLocal<>();

    private static volatile ResourceHandles resourceHandles;
    private static volatile WritableHandles writableHandles;
    private static volatile ElementHandles elementHandles;
    private static volatile AtlasHandles atlasHandles;
    private static volatile ModelSourceHandles modelSourceHandles;
    private static volatile ArchiveWriterHandles archiveWriterHandles;

    private RuntimeExportScope() {}

    /**
     * Enters a scoped export clone context and records clean source atlas pages before cloning.
     *
     * @param sourceModel the source {@code CModelSource} being cloned for runtime export
     */
    public static void enter(final Object sourceModel) {
        final ScopeState existing = ACTIVE_SCOPE.get();
        if (existing != null) {
            existing.depth++;
            return;
        }
        final ScopeState created = new ScopeState();
        ACTIVE_SCOPE.set(created);
        if (sourceModel != null) {
            captureCleanAtlases(sourceModel, created);
        }
    }

    /**
     * Leaves the active export clone context and releases all retained token references on exit.
     */
    public static void exit() {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null) {
            PENDING_ATLAS.remove();
            return;
        }
        state.depth--;
        if (state.depth <= 0) {
            PENDING_ATLAS.remove();
            ACTIVE_SCOPE.remove();
        }
    }

    /**
     * Returns whether the current thread is inside an active runtime export clone scope.
     *
     * @return {@code true} when token-based image transfer is enabled on this thread
     */
    public static boolean isActive() {
        return ACTIVE_SCOPE.get() != null;
    }

    /**
     * Enters a re-entrant throwaway export edit scope that suppresses discarded Undo snapshots.
     */
    public static void enterThrowawayExportEdit() {
        final int[] depth = THROWAWAY_EDIT_DEPTH.get();
        if (depth != null) {
            depth[0]++;
            return;
        }
        THROWAWAY_EDIT_DEPTH.set(new int[] {1});
    }

    /**
     * Leaves the active throwaway export edit scope and clears thread-local state at depth zero.
     */
    public static void exitThrowawayExportEdit() {
        final int[] depth = THROWAWAY_EDIT_DEPTH.get();
        if (depth == null) {
            return;
        }
        depth[0]--;
        if (depth[0] <= 0) {
            THROWAWAY_EDIT_DEPTH.remove();
        }
    }

    /**
     * Returns whether the current thread is executing a throwaway export model edit.
     *
     * @return {@code true} when discarded Undo snapshots can be elided on this thread
     */
    public static boolean isThrowawayExportEditActive() {
        return THROWAWAY_EDIT_DEPTH.get() != null;
    }

    /**
     * Stashes an in-memory JDOM {@code Document} produced during export cloning when no external
     * archive entries were written, allowing {@code deserializeFromBytes} to consume it directly.
     *
     * @param xmlWriter active host {@code XmlWriter}
     * @param document serialized JDOM {@code Document}
     * @return opaque marker byte array when stashed, or {@code null} to run stock archive serialization
     */
    public static byte[] tryStashClonedDocument(final Object xmlWriter, final Object document) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || xmlWriter == null || document == null) {
            return null;
        }
        try {
            final ArchiveWriterHandles handles = resolveArchiveWriterHandles(xmlWriter.getClass());
            final Object fileWriter = handles.getFileWriter.invokeExact(xmlWriter);
            if (fileWriter == null) {
                return null;
            }
            final Object fileNames = handles.fileNameSet.invokeExact(fileWriter);
            if (!(fileNames instanceof Set<?> set) || !set.isEmpty()) {
                return null;
            }
            state.stashedDocument = document;
            return FAST_CLONE_MARKER;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    /**
     * Consumes the stashed in-memory JDOM {@code Document} when {@code bytes} matches the marker
     * returned by {@link #tryStashClonedDocument(Object, Object)}.
     *
     * @param bytes serialized payload passed to {@code UUSerialize.deserializeFromBytes}
     * @return stashed JDOM {@code Document}, or {@code null} for stock archive deserialization
     */
    public static Object tryTakeClonedDocument(final byte[] bytes) {
        if (bytes != FAST_CLONE_MARKER) {
            return null;
        }
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || state.stashedDocument == null) {
            return null;
        }
        final Object doc = state.stashedDocument;
        state.stashedDocument = null;
        return doc;
    }

    /**
     * Stores a defensive clone of a non-empty {@code float[]} during active export cloning and
     * returns a compact token string to avoid decimal formatting and XML escaping.
     *
     * @param value host {@code float[]} instance
     * @return compact token string referencing the stored clone
     */
    public static String storeFloatArray(final Object value) {
        final ScopeState state = ACTIVE_SCOPE.get();
        final float[] source = (float[]) value;
        final int index = state.floatArrays.size();
        state.floatArrays.add(source.clone());
        return FLOAT_TOKEN_PREFIX + index;
    }

    /**
     * Resolves a compact float-array token emitted by {@link #storeFloatArray(Object)}.
     *
     * @param text XML element text
     * @return cloned {@code float[]} when {@code text} is an active scope token, otherwise {@code null}
     */
    public static float[] tryTakeFloatArray(final String text) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null) {
            return null;
        }
        final int index = parseTokenIndex(text, FLOAT_TOKEN_KIND, state.floatArrays.size());
        return index >= 0 ? state.floatArrays.get(index) : null;
    }

    /**
     * Resolves a compact float-array token from a split token list when stock deserialization runs.
     *
     * @param tokens split XML text tokens passed to {@code com.live2d.serialize.impl.G.a(int, List)}
     * @return cloned {@code float[]} when {@code tokens} contains a single active scope token
     */
    public static float[] tryTakeFloatArrayFromList(final List<?> tokens) {
        final String single = singleStringToken(tokens);
        return single != null ? tryTakeFloatArray(single) : null;
    }

    /**
     * Stores a defensive clone of a non-empty {@code int[]} during active export cloning.
     *
     * @param value host {@code int[]} instance
     * @return compact token string referencing the stored clone
     */
    public static String storeIntArray(final Object value) {
        final ScopeState state = ACTIVE_SCOPE.get();
        final int[] source = (int[]) value;
        final int index = state.intArrays.size();
        state.intArrays.add(source.clone());
        return INT_TOKEN_PREFIX + index;
    }

    /**
     * Resolves a compact int-array token emitted by {@link #storeIntArray(Object)}.
     *
     * @param text XML element text
     * @return cloned {@code int[]} when {@code text} is an active scope token, otherwise {@code null}
     */
    public static int[] tryTakeIntArray(final String text) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null) {
            return null;
        }
        final int index = parseTokenIndex(text, INT_TOKEN_KIND, state.intArrays.size());
        return index >= 0 ? state.intArrays.get(index) : null;
    }

    /**
     * Resolves a compact int-array token from a split token list during deserialization.
     *
     * @param tokens split XML text tokens passed to {@code com.live2d.serialize.impl.H.a(int, List)}
     * @return cloned {@code int[]} when {@code tokens} contains a single active scope token
     */
    public static int[] tryTakeIntArrayFromList(final List<?> tokens) {
        final String single = singleStringToken(tokens);
        return single != null ? tryTakeIntArray(single) : null;
    }

    /**
     * Stores a defensive clone of a non-empty {@code double[]} during active export cloning.
     *
     * @param value host {@code double[]} instance
     * @return compact token string referencing the stored clone
     */
    public static String storeDoubleArray(final Object value) {
        final ScopeState state = ACTIVE_SCOPE.get();
        final double[] source = (double[]) value;
        final int index = state.doubleArrays.size();
        state.doubleArrays.add(source.clone());
        return DOUBLE_TOKEN_PREFIX + index;
    }

    /**
     * Resolves a compact double-array token emitted by {@link #storeDoubleArray(Object)}.
     *
     * @param text XML element text
     * @return cloned {@code double[]} when {@code text} is an active scope token, otherwise {@code null}
     */
    public static double[] tryTakeDoubleArray(final String text) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null) {
            return null;
        }
        final int index = parseTokenIndex(text, DOUBLE_TOKEN_KIND, state.doubleArrays.size());
        return index >= 0 ? state.doubleArrays.get(index) : null;
    }

    /**
     * Resolves a compact double-array token from a split token list during deserialization.
     *
     * @param tokens split XML text tokens passed to {@code com.live2d.serialize.impl.D.a(int, List)}
     * @return cloned {@code double[]} when {@code tokens} contains a single active scope token
     */
    public static double[] tryTakeDoubleArrayFromList(final List<?> tokens) {
        final String single = singleStringToken(tokens);
        return single != null ? tryTakeDoubleArray(single) : null;
    }

    /**
     * Stores a defensive clone of a non-empty {@code boolean[]} during active export cloning.
     *
     * @param value host {@code boolean[]} instance
     * @return compact token string referencing the stored clone
     */
    public static String storeBooleanArray(final Object value) {
        final ScopeState state = ACTIVE_SCOPE.get();
        final boolean[] source = (boolean[]) value;
        final int index = state.booleanArrays.size();
        state.booleanArrays.add(source.clone());
        return BOOLEAN_TOKEN_PREFIX + index;
    }

    /**
     * Resolves a compact boolean-array token emitted by {@link #storeBooleanArray(Object)}.
     *
     * @param text XML element text
     * @return cloned {@code boolean[]} when {@code text} is an active scope token, otherwise {@code null}
     */
    public static boolean[] tryTakeBooleanArray(final String text) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null) {
            return null;
        }
        final int index = parseTokenIndex(text, BOOLEAN_TOKEN_KIND, state.booleanArrays.size());
        return index >= 0 ? state.booleanArrays.get(index) : null;
    }

    /**
     * Resolves a compact boolean-array token from a split token list during deserialization.
     *
     * @param tokens split XML text tokens passed to {@code com.live2d.serialize.impl.z.a(int, List)}
     * @return cloned {@code boolean[]} when {@code tokens} contains a single active scope token
     */
    public static boolean[] tryTakeBooleanArrayFromList(final List<?> tokens) {
        final String single = singleStringToken(tokens);
        return single != null ? tryTakeBooleanArray(single) : null;
    }

    private static int parseTokenIndex(final String text, final char expectedKind, final int size) {
        if (text == null
                || text.length() <= TOKEN_PREFIX_LEN
                || text.charAt(0) != TOKEN_PREFIX_CHAR
                || text.charAt(1) != expectedKind) {
            return -1;
        }
        try {
            final int index = Integer.parseInt(text, TOKEN_PREFIX_LEN, text.length(), RADIX_TEN);
            return index >= 0 && index < size ? index : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static String singleStringToken(final List<?> tokens) {
        if (tokens == null || tokens.size() != 1) {
            return null;
        }
        return tokens.get(0) instanceof String s ? s : null;
    }

    /**
     * Serializes {@code CImageResource} into a lightweight scope token when exporting on-thread.
     *
     * @param resource target {@code CImageResource} instance
     * @param element XML element receiving metadata attributes
     * @return {@code true} if token transfer handled serialization, {@code false} for stock path
     */
    public static boolean trySerializeImageResource(final Object resource, final Object element) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || resource == null || element == null) {
            return false;
        }
        try {
            final ResourceHandles res = resolveResourceHandles(resource.getClass());
            final Object image = res.imageGet.invokeExact(resource);
            final byte[] imageBuf = (byte[]) res.imageFileBufGet.invokeExact(resource);
            if (image == null && imageBuf == null) {
                return false;
            }
            final Object previewImage = res.previewImageGet.invokeExact(resource);
            final byte[] previewBuf = (byte[]) res.previewImageFileBufGet.invokeExact(resource);
            final int width = (int) res.widthGet.invokeExact(resource);
            final int height = (int) res.heightGet.invokeExact(resource);
            final Object type = res.typeGet.invokeExact(resource);

            final long id = state.nextTokenId++;
            state.resources.put(
                    id, new ResourceSnapshot(width, height, type, image, imageBuf, previewImage, previewBuf));
            final ElementHandles elem = resolveElementHandles(element.getClass());
            elem.setAttribute.invokeExact(element, IMAGE_RESOURCE_TOKEN_ATTR, Long.toString(id));
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Restores a {@code CImageResource} from its scope token without decoding PNG payloads.
     *
     * @param resource newly allocated {@code CImageResource} target
     * @param element XML element carrying serialization attributes
     * @return {@code true} if token transfer restored the resource, {@code false} for stock path
     */
    public static boolean tryDeserializeImageResource(final Object resource, final Object element) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || resource == null || element == null) {
            return false;
        }
        try {
            final ElementHandles elem = resolveElementHandles(element.getClass());
            final String tokenStr = (String) elem.getAttributeValue.invokeExact(element, IMAGE_RESOURCE_TOKEN_ATTR);
            if (tokenStr == null || tokenStr.isEmpty()) {
                return false;
            }
            final long id = Long.parseLong(tokenStr);
            final ResourceSnapshot snap = state.resources.get(id);
            if (snap == null) {
                return false;
            }
            final ResourceHandles res = resolveResourceHandles(resource.getClass());
            res.widthSet.invokeExact(resource, snap.width);
            res.heightSet.invokeExact(resource, snap.height);
            res.typeSet.invokeExact(resource, snap.type);
            res.imageSet.invokeExact(resource, snap.image);
            res.imageFileBufSet.invokeExact(resource, snap.imageBuf);
            res.previewImageSet.invokeExact(resource, snap.previewImage);
            res.previewImageFileBufSet.invokeExact(resource, snap.previewBuf);
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Serializes standalone {@code CWritableImage} metadata via an opaque scope token.
     *
     * @param writable source {@code CWritableImage} instance
     * @param element XML element receiving serialization attributes
     * @return {@code true} if token transfer handled serialization, {@code false} for stock path
     */
    public static boolean trySerializeWritableImage(final Object writable, final Object element) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || writable == null || element == null) {
            return false;
        }
        try {
            final WritableHandles wi = resolveWritableHandles(writable.getClass());
            final BufferedImage buf = (BufferedImage) wi.getJBufferedImage.invokeExact(writable);
            final byte[] preloadedBytes = (byte[]) wi.preloadedBytesGet.invokeExact(writable);
            final Object preloadedType = wi.preloadedTypeGet.invokeExact(writable);
            final Integer preloadedW = (Integer) wi.preloadedWidthGet.invokeExact(writable);
            final Integer preloadedH = (Integer) wi.preloadedHeightGet.invokeExact(writable);

            final long id = state.nextTokenId++;
            state.writables.put(id, new WritableSnapshot(buf, preloadedBytes, preloadedType, preloadedW, preloadedH));
            final ElementHandles elem = resolveElementHandles(element.getClass());
            elem.setAttribute.invokeExact(element, WRITABLE_IMAGE_TOKEN_ATTR, Long.toString(id));
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Restores a standalone {@code CWritableImage} from its scope token without PNG re-encoding.
     *
     * @param writable newly created {@code CWritableImage} instance
     * @param element XML element carrying serialization attributes
     * @return {@code true} if token transfer restored the image, {@code false} for stock path
     */
    public static boolean tryDeserializeWritableImage(final Object writable, final Object element) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || writable == null || element == null) {
            return false;
        }
        try {
            final ElementHandles elem = resolveElementHandles(element.getClass());
            final String tokenStr = (String) elem.getAttributeValue.invokeExact(element, WRITABLE_IMAGE_TOKEN_ATTR);
            if (tokenStr == null || tokenStr.isEmpty()) {
                return false;
            }
            final long id = Long.parseLong(tokenStr);
            final WritableSnapshot snap = state.writables.get(id);
            if (snap == null) {
                return false;
            }
            final WritableHandles wi = resolveWritableHandles(writable.getClass());
            wi.jImageSet.invokeExact(writable, (Object) snap.bufferedImage);
            wi.preloadedBytesSet.invokeExact(writable, snap.preloadedBytes);
            wi.preloadedTypeSet.invokeExact(writable, snap.preloadedType);
            wi.preloadedWidthSet.invokeExact(writable, snap.preloadedWidth);
            wi.preloadedHeightSet.invokeExact(writable, snap.preloadedHeight);
            return true;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    /**
     * Records the {@code CTextureAtlas} entering {@code onDeserialized} so post-deserialization
     * cleanup need not reload {@code this} at dead-local return points.
     *
     * @param atlas deserializing {@code CTextureAtlas} instance
     */
    public static void beginAtlasDeserialized(final Object atlas) {
        if (ACTIVE_SCOPE.get() != null && atlas != null) {
            PENDING_ATLAS.set(atlas);
        }
    }

    /**
     * Completes clean atlas dirty-state propagation for the atlas recorded by
     * {@link #beginAtlasDeserialized(Object)}.
     */
    public static void endAtlasDeserialized() {
        final Object atlas = PENDING_ATLAS.get();
        PENDING_ATLAS.remove();
        if (atlas != null) {
            restoreCleanAtlasState(atlas);
        }
    }

    /**
     * Propagates clean source atlas dirty state onto the deserialized clone so up-to-date pages
     * skip redundant {@code AtlasCacheReuseDelegate} hashing and second rebuilds.
     *
     * @param atlas deserialized {@code CTextureAtlas} instance
     */
    public static void restoreCleanAtlasState(final Object atlas) {
        final ScopeState state = ACTIVE_SCOPE.get();
        if (state == null || atlas == null || state.cleanAtlasGuids.isEmpty()) {
            return;
        }
        try {
            final AtlasHandles ah = resolveAtlasHandles(atlas.getClass());
            final Object guid = ah.guid.invokeExact(atlas);
            final String uuid = guid == null ? null : (String) ah.getUuidString.invokeExact(guid);
            if (uuid == null || !state.cleanAtlasGuids.contains(uuid)) {
                return;
            }
            final Object cachedResource = ah.cachedAtlasImage.invokeExact(atlas);
            if (cachedResource == null) {
                return;
            }
            final ResourceHandles res = resolveResourceHandles(cachedResource.getClass());
            if (res.imageGet.invokeExact(cachedResource) != null) {
                ah.isDirtySet.invokeExact(atlas, false);
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Fast {@code TYPE_INT_ARGB} replacement for {@code CWritableImage.forceCopy(BufferedImage, int)}.
     *
     * @param source input {@code BufferedImage}
     * @param targetType requested {@code BufferedImage} type constant
     * @return copied image preserving {@code source.flush()}, or {@code null} to fall back
     */
    public static BufferedImage fastForceCopy(final BufferedImage source, final int targetType) {
        if (source == null
                || targetType != BufferedImage.TYPE_INT_ARGB
                || source.getType() != BufferedImage.TYPE_INT_ARGB) {
            return null;
        }
        final DataBuffer buffer = source.getRaster().getDataBuffer();
        if (!(buffer instanceof DataBufferInt srcInt) || srcInt.getNumBanks() != 1 || srcInt.getOffset() != 0) {
            return null;
        }
        final int width = source.getWidth();
        final int height = source.getHeight();
        final int[] srcData = srcInt.getData();
        if ((long) width * height > srcData.length) {
            return null;
        }
        final BufferedImage copy = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final int[] dstData = ((DataBufferInt) copy.getRaster().getDataBuffer()).getData();
        System.arraycopy(srcData, 0, dstData, 0, width * height);
        source.flush();
        return copy;
    }

    /**
     * Checks whether any object in {@code modelSource} carries an extended-interpolation extension.
     *
     * @param modelSource cloned {@code CModelSource} instance
     * @return {@code true} if extended-interpolation post-pass and 2nd setup must execute
     */
    public static boolean needsExtendedInterpolationPass(final Object modelSource) {
        if (modelSource == null) {
            return true;
        }
        try {
            final ModelSourceHandles mh = resolveModelSourceHandles(modelSource.getClass());
            final Object objects = mh.getAllObjects.invokeExact(modelSource);
            if (!(objects instanceof Iterable<?> iterable)) {
                return true;
            }
            for (final Object controllable : iterable) {
                if (controllable == null) {
                    continue;
                }
                final Object extensions = mh.getExtensions.invokeExact(controllable);
                if (extensions instanceof Iterable<?> extList) {
                    for (final Object ext : extList) {
                        if (ext != null
                                && EXTENDED_INTERP_EXT_SIMPLE.equals(
                                        ext.getClass().getSimpleName())) {
                            return true;
                        }
                    }
                }
            }
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return true;
        }
    }

    /**
     * Returns the page images of a model whose atlases the export clone reuses without a rebuild.
     *
     * <p>Returns {@code null} unless every atlas is clean or locked and already materialized, because
     * a partial set cannot predict which pages the export will encode.</p>
     *
     * @param sourceModel source {@code CModelSource} entering an export clone
     * @return one materialized page image per atlas in atlas order, or {@code null} when unavailable
     */
    public static BufferedImage[] tryCaptureCleanAtlasImages(final Object sourceModel) {
        if (sourceModel == null) {
            return null;
        }
        try {
            final ModelSourceHandles mh = resolveModelSourceHandles(sourceModel.getClass());
            final Object texMgr = mh.getTextureManager.invokeExact(sourceModel);
            if (texMgr == null) {
                return null;
            }
            final Object atlases = mh.getTextureAtlases.invokeExact(texMgr);
            if (!(atlases instanceof List<?> list) || list.isEmpty()) {
                return null;
            }
            final AtlasHandles ah = resolveAtlasHandles(list.get(0).getClass());
            final BufferedImage[] pages = new BufferedImage[list.size()];
            for (int i = 0; i < list.size(); i++) {
                final BufferedImage page = captureAtlasPage(ah, list.get(i));
                if (page == null) {
                    return null;
                }
                pages[i] = page;
            }
            return pages;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return null;
        }
    }

    private static BufferedImage captureAtlasPage(final AtlasHandles ah, final Object atlas) throws Throwable {
        final Object cachedRes = cleanAtlasResource(ah, atlas);
        if (cachedRes == null) {
            return null;
        }
        final Object writable =
                resolveResourceHandles(cachedRes.getClass()).imageGet.invokeExact(cachedRes);
        return (BufferedImage)
                resolveWritableHandles(writable.getClass()).getJBufferedImage.invokeExact(writable);
    }

    /**
     * Returns the cached image resource of an atlas whose pixels stay final for the whole export.
     *
     * @param ah reflection handles of the atlas class
     * @param atlas candidate {@code CTextureAtlas}
     * @return cached resource that needs no rebuild, or {@code null} when the atlas needs one
     */
    private static Object cleanAtlasResource(final AtlasHandles ah, final Object atlas) throws Throwable {
        if (atlas == null) {
            return null;
        }
        final boolean dirty = (boolean) ah.isDirtyGet.invokeExact(atlas);
        final boolean locked = (boolean) ah.lockCachedAtlasImage.invokeExact(atlas);
        final Object cachedRes = ah.cachedAtlasImage.invokeExact(atlas);
        if (cachedRes == null || (!locked && dirty)) {
            return null;
        }
        final ResourceHandles rh = resolveResourceHandles(cachedRes.getClass());
        if (rh.imageGet.invokeExact(cachedRes) == null) {
            return null;
        }
        if ((int) rh.widthGet.invokeExact(cachedRes) != (int) ah.width.invokeExact(atlas)
                || (int) rh.heightGet.invokeExact(cachedRes) != (int) ah.height.invokeExact(atlas)) {
            return null;
        }
        return cachedRes;
    }

    private static void captureCleanAtlases(final Object sourceModel, final ScopeState state) {
        try {
            final ModelSourceHandles mh = resolveModelSourceHandles(sourceModel.getClass());
            final Object texMgr = mh.getTextureManager.invokeExact(sourceModel);
            if (texMgr == null) {
                return;
            }
            final Object atlases = mh.getTextureAtlases.invokeExact(texMgr);
            if (!(atlases instanceof List<?> list) || list.isEmpty()) {
                return;
            }
            final AtlasHandles ah = resolveAtlasHandles(list.get(0).getClass());
            for (final Object atlas : list) {
                if (cleanAtlasResource(ah, atlas) == null) {
                    continue;
                }
                final Object guid = ah.guid.invokeExact(atlas);
                if (guid != null) {
                    final String uuid = (String) ah.getUuidString.invokeExact(guid);
                    state.cleanAtlasGuids.add(String.valueOf(uuid));
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static ResourceHandles resolveResourceHandles(final Class<?> resClass)
            throws HostHandles.HostMemberRefused {
        ResourceHandles cached = resourceHandles;
        if (cached != null && cached.owner == resClass) {
            return cached;
        }
        synchronized (RuntimeExportScope.class) {
            cached = resourceHandles;
            if (cached != null && cached.owner == resClass) {
                return cached;
            }
            cached = new ResourceHandles(resClass);
            resourceHandles = cached;
            return cached;
        }
    }

    private static WritableHandles resolveWritableHandles(final Class<?> wiClass) throws HostHandles.HostMemberRefused {
        WritableHandles cached = writableHandles;
        if (cached != null && cached.owner == wiClass) {
            return cached;
        }
        synchronized (RuntimeExportScope.class) {
            cached = writableHandles;
            if (cached != null && cached.owner == wiClass) {
                return cached;
            }
            cached = new WritableHandles(wiClass);
            writableHandles = cached;
            return cached;
        }
    }

    private static ElementHandles resolveElementHandles(final Class<?> elemClass) throws HostHandles.HostMemberRefused {
        ElementHandles cached = elementHandles;
        if (cached != null && cached.owner == elemClass) {
            return cached;
        }
        synchronized (RuntimeExportScope.class) {
            cached = elementHandles;
            if (cached != null && cached.owner == elemClass) {
                return cached;
            }
            cached = new ElementHandles(elemClass);
            elementHandles = cached;
            return cached;
        }
    }

    private static AtlasHandles resolveAtlasHandles(final Class<?> atlasClass) throws HostHandles.HostMemberRefused {
        AtlasHandles cached = atlasHandles;
        if (cached != null && cached.owner == atlasClass) {
            return cached;
        }
        synchronized (RuntimeExportScope.class) {
            cached = atlasHandles;
            if (cached != null && cached.owner == atlasClass) {
                return cached;
            }
            cached = new AtlasHandles(atlasClass);
            atlasHandles = cached;
            return cached;
        }
    }

    private static ModelSourceHandles resolveModelSourceHandles(final Class<?> msClass)
            throws HostHandles.HostMemberRefused {
        ModelSourceHandles cached = modelSourceHandles;
        if (cached != null && cached.owner == msClass) {
            return cached;
        }
        synchronized (RuntimeExportScope.class) {
            cached = modelSourceHandles;
            if (cached != null && cached.owner == msClass) {
                return cached;
            }
            cached = new ModelSourceHandles(msClass);
            modelSourceHandles = cached;
            return cached;
        }
    }

    private static ArchiveWriterHandles resolveArchiveWriterHandles(final Class<?> xmlWriterClass)
            throws HostHandles.HostMemberRefused {
        ArchiveWriterHandles cached = archiveWriterHandles;
        if (cached != null && cached.owner == xmlWriterClass) {
            return cached;
        }
        synchronized (RuntimeExportScope.class) {
            cached = archiveWriterHandles;
            if (cached != null && cached.owner == xmlWriterClass) {
                return cached;
            }
            cached = new ArchiveWriterHandles(xmlWriterClass);
            archiveWriterHandles = cached;
            return cached;
        }
    }

    private static final class ScopeState {
        private int depth = 1;
        private long nextTokenId = 1L;
        private Object stashedDocument;
        private final List<float[]> floatArrays = new ArrayList<>();
        private final List<int[]> intArrays = new ArrayList<>();
        private final List<double[]> doubleArrays = new ArrayList<>();
        private final List<boolean[]> booleanArrays = new ArrayList<>();
        private final Map<Long, ResourceSnapshot> resources = new HashMap<>();
        private final Map<Long, WritableSnapshot> writables = new HashMap<>();
        private final Set<String> cleanAtlasGuids = new HashSet<>();
    }

    private static final class ResourceSnapshot {
        private final int width;
        private final int height;
        private final Object type;
        private final Object image;
        private final byte[] imageBuf;
        private final Object previewImage;
        private final byte[] previewBuf;

        ResourceSnapshot(
                final int width,
                final int height,
                final Object type,
                final Object image,
                final byte[] imageBuf,
                final Object previewImage,
                final byte[] previewBuf) {
            this.width = width;
            this.height = height;
            this.type = type;
            this.image = image;
            this.imageBuf = imageBuf;
            this.previewImage = previewImage;
            this.previewBuf = previewBuf;
        }
    }

    private static final class WritableSnapshot {
        private final BufferedImage bufferedImage;
        private final byte[] preloadedBytes;
        private final Object preloadedType;
        private final Integer preloadedWidth;
        private final Integer preloadedHeight;

        WritableSnapshot(
                final BufferedImage bufferedImage,
                final byte[] preloadedBytes,
                final Object preloadedType,
                final Integer preloadedWidth,
                final Integer preloadedHeight) {
            this.bufferedImage = bufferedImage;
            this.preloadedBytes = preloadedBytes;
            this.preloadedType = preloadedType;
            this.preloadedWidth = preloadedWidth;
            this.preloadedHeight = preloadedHeight;
        }
    }

    private static final class ResourceHandles {
        private static final MethodType GET_INT = MethodType.methodType(int.class, Object.class);
        private static final MethodType SET_INT = MethodType.methodType(void.class, Object.class, int.class);
        private static final MethodType GET_OBJ = MethodType.methodType(Object.class, Object.class);
        private static final MethodType SET_OBJ = MethodType.methodType(void.class, Object.class, Object.class);
        private static final MethodType GET_BYTES = MethodType.methodType(byte[].class, Object.class);
        private static final MethodType SET_BYTES = MethodType.methodType(void.class, Object.class, byte[].class);

        private final Class<?> owner;
        private final MethodHandle widthGet;
        private final MethodHandle widthSet;
        private final MethodHandle heightGet;
        private final MethodHandle heightSet;
        private final MethodHandle typeGet;
        private final MethodHandle typeSet;
        private final MethodHandle imageGet;
        private final MethodHandle imageSet;
        private final MethodHandle imageFileBufGet;
        private final MethodHandle imageFileBufSet;
        private final MethodHandle previewImageGet;
        private final MethodHandle previewImageSet;
        private final MethodHandle previewImageFileBufGet;
        private final MethodHandle previewImageFileBufSet;

        ResourceHandles(final Class<?> owner) throws HostHandles.HostMemberRefused {
            this.owner = owner;
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, owner.getClassLoader());
            this.widthGet = binder.getter(owner, "imageResource.width.get", GET_INT);
            this.widthSet = binder.setter(owner, "imageResource.width.set", SET_INT);
            this.heightGet = binder.getter(owner, "imageResource.height.get", GET_INT);
            this.heightSet = binder.setter(owner, "imageResource.height.set", SET_INT);
            this.typeGet = binder.getter(owner, "imageResource.type.get", GET_OBJ);
            this.typeSet = binder.setter(owner, "imageResource.type.set", SET_OBJ);
            this.imageGet = binder.getter(owner, "imageResource.image.get", GET_OBJ);
            this.imageSet = binder.setter(owner, "imageResource.image.set", SET_OBJ);
            this.imageFileBufGet = binder.getter(owner, "imageResource.imageFileBuf.get", GET_BYTES);
            this.imageFileBufSet = binder.setter(owner, "imageResource.imageFileBuf.set", SET_BYTES);
            this.previewImageGet = binder.getter(owner, "imageResource.previewImage.get", GET_OBJ);
            this.previewImageSet = binder.setter(owner, "imageResource.previewImage.set", SET_OBJ);
            this.previewImageFileBufGet = binder.getter(owner, "imageResource.previewImageFileBuf.get", GET_BYTES);
            this.previewImageFileBufSet = binder.setter(owner, "imageResource.previewImageFileBuf.set", SET_BYTES);
        }
    }

    private static final class WritableHandles {
        private static final MethodType GET_BUFFERED = MethodType.methodType(BufferedImage.class, Object.class);
        private static final MethodType GET_BYTES = MethodType.methodType(byte[].class, Object.class);
        private static final MethodType SET_BYTES = MethodType.methodType(void.class, Object.class, byte[].class);
        private static final MethodType GET_OBJ = MethodType.methodType(Object.class, Object.class);
        private static final MethodType SET_OBJ = MethodType.methodType(void.class, Object.class, Object.class);
        private static final MethodType GET_INTEGER = MethodType.methodType(Integer.class, Object.class);
        private static final MethodType SET_INTEGER = MethodType.methodType(void.class, Object.class, Integer.class);

        private final Class<?> owner;
        private final MethodHandle getJBufferedImage;
        private final MethodHandle jImageSet;
        private final MethodHandle preloadedBytesGet;
        private final MethodHandle preloadedBytesSet;
        private final MethodHandle preloadedTypeGet;
        private final MethodHandle preloadedTypeSet;
        private final MethodHandle preloadedWidthGet;
        private final MethodHandle preloadedWidthSet;
        private final MethodHandle preloadedHeightGet;
        private final MethodHandle preloadedHeightSet;

        WritableHandles(final Class<?> owner) throws HostHandles.HostMemberRefused {
            this.owner = owner;
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, owner.getClassLoader());
            this.getJBufferedImage = binder.virtual(owner, "writableImage.getJBufferedImage", GET_BUFFERED);
            this.jImageSet = binder.setter("cImage.jImage.set", SET_OBJ);
            this.preloadedBytesGet = binder.getter(owner, "writableImage.preloadedBytes.get", GET_BYTES);
            this.preloadedBytesSet = binder.setter(owner, "writableImage.preloadedBytes.set", SET_BYTES);
            this.preloadedTypeGet = binder.getter(owner, "writableImage.preloadedType.get", GET_OBJ);
            this.preloadedTypeSet = binder.setter(owner, "writableImage.preloadedType.set", SET_OBJ);
            this.preloadedWidthGet = binder.getter(owner, "writableImage.preloadedWidth.get", GET_INTEGER);
            this.preloadedWidthSet = binder.setter(owner, "writableImage.preloadedWidth.set", SET_INTEGER);
            this.preloadedHeightGet = binder.getter(owner, "writableImage.preloadedHeight.get", GET_INTEGER);
            this.preloadedHeightSet = binder.setter(owner, "writableImage.preloadedHeight.set", SET_INTEGER);
        }
    }

    private static final class ElementHandles {
        private final Class<?> owner;
        private final MethodHandle setAttribute;
        private final MethodHandle getAttributeValue;

        ElementHandles(final Class<?> owner) throws HostHandles.HostMemberRefused {
            this.owner = owner;
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, owner.getClassLoader());
            this.setAttribute = binder.virtual(
                    owner,
                    "jdomElement.setAttribute",
                    MethodType.methodType(void.class, Object.class, String.class, String.class));
            this.getAttributeValue = binder.virtual(
                    owner,
                    "jdomElement.getAttributeValue",
                    MethodType.methodType(String.class, Object.class, String.class));
        }
    }

    private static final class AtlasHandles {
        private final Class<?> owner;
        private final MethodHandle width;
        private final MethodHandle height;
        private final MethodHandle cachedAtlasImage;
        private final MethodHandle lockCachedAtlasImage;
        private final MethodHandle isDirtyGet;
        private final MethodHandle isDirtySet;
        private final MethodHandle guid;
        private final MethodHandle getUuidString;

        AtlasHandles(final Class<?> owner) throws HostHandles.HostMemberRefused {
            this.owner = owner;
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, owner.getClassLoader());
            this.width = binder.getter(owner, "textureAtlas.width", MethodType.methodType(int.class, Object.class));
            this.height = binder.getter(owner, "textureAtlas.height", MethodType.methodType(int.class, Object.class));
            this.cachedAtlasImage = binder.getter(
                    owner, "textureAtlas.cachedAtlasImage", MethodType.methodType(Object.class, Object.class));
            this.lockCachedAtlasImage = binder.getter(
                    owner, "textureAtlas.lockCachedAtlasImage", MethodType.methodType(boolean.class, Object.class));
            this.isDirtyGet = binder.getter(
                    owner, "textureAtlas.isDirty.get", MethodType.methodType(boolean.class, Object.class));
            this.isDirtySet = binder.setter(
                    owner, "textureAtlas.isDirty.set", MethodType.methodType(void.class, Object.class, boolean.class));
            this.guid = binder.getter(owner, "textureAtlas.guid", MethodType.methodType(Object.class, Object.class));
            this.getUuidString =
                    binder.virtual("guid.getUuidString", MethodType.methodType(String.class, Object.class));
        }
    }

    private static final class ModelSourceHandles {
        private static final MethodType GET_OBJ = MethodType.methodType(Object.class, Object.class);

        private final Class<?> owner;
        private final MethodHandle getTextureManager;
        private final MethodHandle getTextureAtlases;
        private final MethodHandle getAllObjects;
        private final MethodHandle getExtensions;

        ModelSourceHandles(final Class<?> owner) throws HostHandles.HostMemberRefused {
            this.owner = owner;
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, owner.getClassLoader());
            this.getTextureManager = binder.virtual(owner, "modelSource.getTextureManager", GET_OBJ);
            this.getTextureAtlases = binder.virtual("textureManager.getTextureAtlases", GET_OBJ);
            this.getAllObjects = binder.virtual(owner, "modelSource.getAllObjects", GET_OBJ);
            this.getExtensions = binder.virtual("controllableSource.getExtensions", GET_OBJ);
        }
    }

    private static final class ArchiveWriterHandles {
        private static final MethodType GET_OBJ = MethodType.methodType(Object.class, Object.class);

        private final Class<?> owner;
        private final MethodHandle getFileWriter;
        private final MethodHandle fileNameSet;

        ArchiveWriterHandles(final Class<?> xmlWriterClass) throws HostHandles.HostMemberRefused {
            this.owner = xmlWriterClass;
            final HostTableHandleBinder binder =
                    HostTableHandleBinder.forLoader(TABLE, xmlWriterClass.getClassLoader());
            this.getFileWriter = binder.virtual(xmlWriterClass, "xmlWriter.getFileWriter", GET_OBJ);
            this.fileNameSet = binder.getter("archiveWriter.fileNameSet", GET_OBJ);
        }
    }
}
