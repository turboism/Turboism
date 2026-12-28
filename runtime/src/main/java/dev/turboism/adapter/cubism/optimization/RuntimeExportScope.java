package dev.turboism.adapter.cubism.optimization;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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

    private static final String CIMAGE_CLASS = "com.live2d.graphics.CImage";
    private static final String EXTENDED_INTERP_EXT_SIMPLE = "CExtendedInterpolationExtension";
    private static final String ATTR_WIDTH = "width";
    private static final String ATTR_HEIGHT = "height";
    private static final String ATTR_TYPE = "type";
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
            final Object fileWriter = HostHandleBinder.invokeMethod(handles.getFileWriter, xmlWriter);
            if (fileWriter == null) {
                return null;
            }
            final Object fileNames = handles.fileNameSet.get(fileWriter);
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
            final Object image = res.image.get(resource);
            final byte[] imageBuf = (byte[]) res.imageFileBuf.get(resource);
            if (image == null && imageBuf == null) {
                return false;
            }
            final Object previewImage = res.previewImage.get(resource);
            final byte[] previewBuf = (byte[]) res.previewImageFileBuf.get(resource);
            final int width = res.width.getInt(resource);
            final int height = res.height.getInt(resource);
            final Object type = res.type.get(resource);

            final long id = state.nextTokenId++;
            state.resources.put(
                    id, new ResourceSnapshot(width, height, type, image, imageBuf, previewImage, previewBuf));
            final ElementHandles elem = resolveElementHandles(element.getClass());
            HostHandleBinder.invokeMethod(elem.setAttribute, element, IMAGE_RESOURCE_TOKEN_ATTR, Long.toString(id));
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
            final Object attr =
                    HostHandleBinder.invokeMethod(elem.getAttributeValue, element, IMAGE_RESOURCE_TOKEN_ATTR);
            if (!(attr instanceof String tokenStr) || tokenStr.isEmpty()) {
                return false;
            }
            final long id = Long.parseLong(tokenStr);
            final ResourceSnapshot snap = state.resources.get(id);
            if (snap == null) {
                return false;
            }
            final ResourceHandles res = resolveResourceHandles(resource.getClass());
            res.width.setInt(resource, snap.width);
            res.height.setInt(resource, snap.height);
            res.type.set(resource, snap.type);
            res.image.set(resource, snap.image);
            res.imageFileBuf.set(resource, snap.imageBuf);
            res.previewImage.set(resource, snap.previewImage);
            res.previewImageFileBuf.set(resource, snap.previewBuf);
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
            final BufferedImage buf = (BufferedImage) HostHandleBinder.invokeMethod(wi.getJBufferedImage, writable);
            final byte[] preloadedBytes = (byte[]) wi.preloadedBytes.get(writable);
            final Object preloadedType = wi.preloadedType.get(writable);
            final Integer preloadedW = (Integer) wi.preloadedWidth.get(writable);
            final Integer preloadedH = (Integer) wi.preloadedHeight.get(writable);

            final long id = state.nextTokenId++;
            state.writables.put(id, new WritableSnapshot(buf, preloadedBytes, preloadedType, preloadedW, preloadedH));
            final ElementHandles elem = resolveElementHandles(element.getClass());
            HostHandleBinder.invokeMethod(elem.setAttribute, element, WRITABLE_IMAGE_TOKEN_ATTR, Long.toString(id));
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
            final Object attr =
                    HostHandleBinder.invokeMethod(elem.getAttributeValue, element, WRITABLE_IMAGE_TOKEN_ATTR);
            if (!(attr instanceof String tokenStr) || tokenStr.isEmpty()) {
                return false;
            }
            final long id = Long.parseLong(tokenStr);
            final WritableSnapshot snap = state.writables.get(id);
            if (snap == null) {
                return false;
            }
            final WritableHandles wi = resolveWritableHandles(writable.getClass());
            wi.jImageField.set(writable, snap.bufferedImage);
            wi.preloadedBytes.set(writable, snap.preloadedBytes);
            wi.preloadedType.set(writable, snap.preloadedType);
            wi.preloadedWidth.set(writable, snap.preloadedWidth);
            wi.preloadedHeight.set(writable, snap.preloadedHeight);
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
            final Object guid = ah.guid.get(atlas);
            final String uuid =
                    guid == null ? null : String.valueOf(HostHandleBinder.invokeMethod(ah.getUuidString, guid));
            if (uuid == null || !state.cleanAtlasGuids.contains(uuid)) {
                return;
            }
            final Object cachedResource = ah.cachedAtlasImage.get(atlas);
            if (cachedResource == null) {
                return;
            }
            final ResourceHandles res = resolveResourceHandles(cachedResource.getClass());
            if (res.image.get(cachedResource) != null) {
                ah.isDirty.setBoolean(atlas, false);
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
            final Object objects = HostHandleBinder.invokeMethod(mh.getAllObjects, modelSource);
            if (!(objects instanceof Iterable<?> iterable)) {
                return true;
            }
            for (final Object controllable : iterable) {
                if (controllable == null) {
                    continue;
                }
                final Object extensions = HostHandleBinder.invokeMethod(mh.getExtensions, controllable);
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
            final Object texMgr = HostHandleBinder.invokeMethod(mh.getTextureManager, sourceModel);
            if (texMgr == null) {
                return null;
            }
            final Object atlases = HostHandleBinder.invokeMethod(mh.getTextureAtlases, texMgr);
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

    private static BufferedImage captureAtlasPage(final AtlasHandles ah, final Object atlas) throws Exception {
        final Object cachedRes = cleanAtlasResource(ah, atlas);
        if (cachedRes == null) {
            return null;
        }
        final Object writable =
                resolveResourceHandles(cachedRes.getClass()).image.get(cachedRes);
        final Object image =
                HostHandleBinder.invokeMethod(resolveWritableHandles(writable.getClass()).getJBufferedImage, writable);
        return image instanceof BufferedImage buffered ? buffered : null;
    }

    /**
     * Returns the cached image resource of an atlas whose pixels stay final for the whole export.
     *
     * @param ah reflection handles of the atlas class
     * @param atlas candidate {@code CTextureAtlas}
     * @return cached resource that needs no rebuild, or {@code null} when the atlas needs one
     */
    private static Object cleanAtlasResource(final AtlasHandles ah, final Object atlas) throws Exception {
        if (atlas == null) {
            return null;
        }
        final boolean dirty = ah.isDirty.getBoolean(atlas);
        final boolean locked = ah.lockCachedAtlasImage.getBoolean(atlas);
        final Object cachedRes = ah.cachedAtlasImage.get(atlas);
        if (cachedRes == null || (!locked && dirty)) {
            return null;
        }
        final ResourceHandles rh = resolveResourceHandles(cachedRes.getClass());
        if (rh.image.get(cachedRes) == null) {
            return null;
        }
        if (rh.width.getInt(cachedRes) != ah.width.getInt(atlas)
                || rh.height.getInt(cachedRes) != ah.height.getInt(atlas)) {
            return null;
        }
        return cachedRes;
    }

    private static void captureCleanAtlases(final Object sourceModel, final ScopeState state) {
        try {
            final ModelSourceHandles mh = resolveModelSourceHandles(sourceModel.getClass());
            final Object texMgr = HostHandleBinder.invokeMethod(mh.getTextureManager, sourceModel);
            if (texMgr == null) {
                return;
            }
            final Object atlases = HostHandleBinder.invokeMethod(mh.getTextureAtlases, texMgr);
            if (!(atlases instanceof List<?> list) || list.isEmpty()) {
                return;
            }
            final AtlasHandles ah = resolveAtlasHandles(list.get(0).getClass());
            for (final Object atlas : list) {
                if (cleanAtlasResource(ah, atlas) == null) {
                    continue;
                }
                final Object guid = ah.guid.get(atlas);
                if (guid != null) {
                    state.cleanAtlasGuids.add(String.valueOf(HostHandleBinder.invokeMethod(ah.getUuidString, guid)));
                }
            }
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private static ResourceHandles resolveResourceHandles(final Class<?> resClass) throws Exception {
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

    private static WritableHandles resolveWritableHandles(final Class<?> wiClass) throws Exception {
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

    private static ElementHandles resolveElementHandles(final Class<?> elemClass) throws Exception {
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

    private static AtlasHandles resolveAtlasHandles(final Class<?> atlasClass) throws Exception {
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

    private static ModelSourceHandles resolveModelSourceHandles(final Class<?> msClass) throws Exception {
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

    private static ArchiveWriterHandles resolveArchiveWriterHandles(final Class<?> xmlWriterClass) throws Exception {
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

    private static Field openField(final Class<?> owner, final String name) throws NoSuchFieldException {
        final Field field = HostHandleBinder.declaredField(owner, name);
        HostHandleBinder.open(field);
        return field;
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
        private final Class<?> owner;
        private final Field width;
        private final Field height;
        private final Field type;
        private final Field image;
        private final Field imageFileBuf;
        private final Field previewImage;
        private final Field previewImageFileBuf;

        ResourceHandles(final Class<?> owner) throws NoSuchFieldException {
            this.owner = owner;
            this.width = openField(owner, ATTR_WIDTH);
            this.height = openField(owner, ATTR_HEIGHT);
            this.type = openField(owner, ATTR_TYPE);
            this.image = openField(owner, "image");
            this.imageFileBuf = openField(owner, "imageFileBuf");
            this.previewImage = openField(owner, "previewImage");
            this.previewImageFileBuf = openField(owner, "previewImageFileBuf");
        }
    }

    private static final class WritableHandles {
        private final Class<?> owner;
        private final Method getJBufferedImage;
        private final Field jImageField;
        private final Field preloadedBytes;
        private final Field preloadedType;
        private final Field preloadedWidth;
        private final Field preloadedHeight;

        WritableHandles(final Class<?> owner)
                throws NoSuchMethodException, NoSuchFieldException, ClassNotFoundException {
            this.owner = owner;
            this.getJBufferedImage =
                    HostHandleBinder.publicMethod(owner, hostSymbol("writableImage.getJBufferedImage"));
            final Class<?> baseClass = HostClassCache.load(owner.getClassLoader(), CIMAGE_CLASS, false);
            this.jImageField = findJImageField(baseClass);
            this.preloadedBytes = openField(owner, "preloadedBytes");
            this.preloadedType = openField(owner, "preloadedType");
            this.preloadedWidth = openField(owner, "preloadedWidth");
            this.preloadedHeight = openField(owner, "preloadedHeight");
        }

        private static Field findJImageField(final Class<?> baseClass) throws NoSuchFieldException {
            for (final String candidate : new String[] {"jImage", "_jImage"}) {
                try {
                    return openField(baseClass, candidate);
                } catch (NoSuchFieldException ignored) {
                    // Check remaining field names across Cubism versions.
                }
            }
            for (final Field f : baseClass.getDeclaredFields()) {
                if (java.awt.Image.class.isAssignableFrom(f.getType())) {
                    HostHandleBinder.open(f);
                    return f;
                }
            }
            throw new NoSuchFieldException("jImage");
        }
    }

    private static final class ElementHandles {
        private final Class<?> owner;
        private final Method setAttribute;
        private final Method getAttributeValue;

        ElementHandles(final Class<?> owner) throws NoSuchMethodException {
            this.owner = owner;
            this.setAttribute = HostHandleBinder.publicMethod(owner, "setAttribute", String.class, String.class);
            this.getAttributeValue = HostHandleBinder.publicMethod(owner, "getAttributeValue", String.class);
        }
    }

    private static final class AtlasHandles {
        private final Class<?> owner;
        private final Field width;
        private final Field height;
        private final Field cachedAtlasImage;
        private final Field lockCachedAtlasImage;
        private final Field isDirty;
        private final Field guid;
        private final Method getUuidString;

        AtlasHandles(final Class<?> owner) throws NoSuchFieldException, NoSuchMethodException, ClassNotFoundException {
            this.owner = owner;
            this.width = openField(owner, ATTR_WIDTH);
            this.height = openField(owner, ATTR_HEIGHT);
            this.cachedAtlasImage = openField(owner, "cachedAtlasImage");
            this.lockCachedAtlasImage = openField(owner, "lockCachedAtlasImage");
            this.isDirty = openField(owner, "isDirty_cachedAtlasImage");
            this.guid = openField(owner, "guid");
            final Class<?> guidClass = HostClassCache.load(owner.getClassLoader(), "com.live2d.type.Guid", false);
            this.getUuidString = HostHandleBinder.publicMethod(guidClass, hostSymbol("guid.getUuidString"));
        }
    }

    private static final class ModelSourceHandles {
        private final Class<?> owner;
        private final Method getTextureManager;
        private final Method getTextureAtlases;
        private final Method getAllObjects;
        private final Method getExtensions;

        ModelSourceHandles(final Class<?> owner) throws NoSuchMethodException, ClassNotFoundException {
            this.owner = owner;
            this.getTextureManager = HostHandleBinder.publicMethod(owner, hostSymbol("modelSource.getTextureManager"));
            this.getTextureAtlases = HostHandleBinder.publicMethod(
                    this.getTextureManager.getReturnType(), hostSymbol("textureManager.getTextureAtlases"));
            this.getAllObjects = HostHandleBinder.publicMethod(owner, hostSymbol("modelSource.getAllObjects"));
            final Class<?> controllableClass = HostClassCache.load(
                    owner.getClassLoader(), "com.live2d.cubism.doc.model.ACParameterControllableSource", false);
            this.getExtensions =
                    HostHandleBinder.publicMethod(controllableClass, hostSymbol("controllableSource.getExtensions"));
        }
    }

    private static final class ArchiveWriterHandles {
        private final Class<?> owner;
        private final Method getFileWriter;
        private final Field fileNameSet;

        ArchiveWriterHandles(final Class<?> xmlWriterClass) throws NoSuchMethodException, NoSuchFieldException {
            this.owner = xmlWriterClass;
            this.getFileWriter = HostHandleBinder.publicMethod(xmlWriterClass, hostSymbol("xmlWriter.getFileWriter"));
            this.fileNameSet = openField(this.getFileWriter.getReturnType(), "fileNameSet");
        }
    }
}
