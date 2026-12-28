package dev.turboism.adapter.cubism.optimization.modelopen;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.adapter.cubism.optimization.RuntimeExportScope;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.geom.AffineTransform;
import java.io.File;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;

/**
 * Hybrid streaming XML deserializer for Cubism {@code UUSerialize.deserialize_exe}.
 *
 * <p>Bypasses full JDOM DOM tree construction for standard primitives, primitive arrays,
 * collections, enums, and {@code ClassSerializer} graphs while materializing only local JDOM
 * subtrees for {@code IXmlSerializable} / {@code CustomClassSerializer} and post-process elements.
 * Any unsupported XML construct or non-fatal failure returns {@link #UNHANDLED} so the host falls
 * back to native JDOM deserialization.</p>
 */
public final class StreamingXmlDeserializeBridge {

    /** Sentinel returned when streaming deserialization declines and native JDOM must run. */
    public static final Object UNHANDLED = new Object();

    private static final String XML_READER_CLASS = "com.live2d.serialize.XmlReader";
    private static final String XML_PARAM_CLASS = "com.live2d.serialize.XmlParam";
    private static final String ARCHIVE_READER_CLASS = "com.live2d.serialize.archiver.ArchiveReader";
    private static final String SERIALIZE_MANAGER_CLASS = "com.live2d.serialize.impl.SerializeManager";
    private static final String CLASS_SERIALIZER_CLASS = "com.live2d.serialize.impl.ClassSerializer";
    private static final String CUSTOM_CLASS_SERIALIZER_CLASS = "com.live2d.serialize.impl.CustomClassSerializer";
    private static final String PROPERTY_SET_CLASS = "com.live2d.serialize.impl.PropertySet";
    private static final String SIMPLE_SERIALIZER_IFACE = OptimizationModelHostNames.SIMPLE_SERIALIZER_IFACE;
    private static final String POST_PROCESS_IFACE = "com.live2d.serialize.IXmlSerializable_postProcess";
    private static final String CARRAY_LIST_CLASS = "com.live2d.type.CArrayList";
    private static final String GUID_CLASS = "com.live2d.type.Guid";
    private static final String EXCLUDED_GUID_CLASS = "com.live2d.type.CParameterControllableGuid";
    private static final String FLOAT_COLOR_CLASS = "com.live2d.type.CFloatColor";
    private static final String AFFINE_CLASS = "com.live2d.type.CAffine";
    private static final String SIZE_CLASS = "com.live2d.type.CSize";
    private static final String ID_CLASS = OptimizationModelHostNames.ID_CLASS;
    private static final String EXCLUDED_ID_CLASS = "com.live2d.cubism.doc.model.id.CParameterControllableId";
    private static final String CANCEL_EXCEPTION_CLASS = OptimizationModelHostNames.CANCEL_EXCEPTION_CLASS;
    private static final int PARALLEL_FLOAT_MIN_COUNT = 64;
    private static final int FLOAT_BATCH_MAX_ARRAYS = 64;
    private static final int FLOAT_BATCH_TARGET_FLOATS = 8_192;
    private static final int MIN_FLOAT_POOL_THREADS = 2;
    private static final int MAX_FLOAT_POOL_THREADS = 4;
    private static final int FLOAT_POOL_QUEUE_CAPACITY = 2_048;
    private static final String FLOAT_POOL_THREAD_NAME = "turboism-xml-float-parse";

    private static volatile ExecutorService floatParsePool;

    private static final String JDOM_FACTORY_CLASS = "org.jdom.UncheckedJDOMFactory";
    private static final String JDOM_ELEMENT_CLASS = "org.jdom.Element";
    private static final String JDOM_ATTRIBUTE_CLASS = "org.jdom.Attribute";
    private static final String JDOM_PI_CLASS = "org.jdom.ProcessingInstruction";
    private static final String JDOM_PARENT_CLASS = "org.jdom.Parent";
    private static final String JDOM_CONTENT_CLASS = "org.jdom.Content";

    private static final String KOTLIN_FUNCTION0_CLASS = "kotlin.jvm.functions.Function0";
    private static final String KOTLIN_MUTABLE_PROP1_CLASS = "kotlin.reflect.KMutableProperty1";
    private static final String KOTLIN_CALLABLE_CLASS = "kotlin.reflect.KCallable";
    private static final String KOTLIN_CALLABLES_JVM_CLASS = "kotlin.reflect.jvm.KCallablesJvm";

    private static final String TAG_ROOT = "root";
    private static final String TAG_SHARED = "shared";
    private static final String TAG_MAIN = "main";
    private static final String TAG_NULL = "null";
    private static final String TAG_STRING = "s";
    private static final String TAG_INT = "i";
    private static final String TAG_FLOAT = "f";
    private static final String TAG_DOUBLE = "d";
    private static final String TAG_LONG = "l";
    private static final String TAG_BOOL = "b";
    private static final String TAG_SHORT = "short";
    private static final String TAG_BYTE = "byte";
    private static final String TAG_CHAR = "char";
    private static final String TAG_FILE = "file";
    private static final String TAG_FLOAT_ARRAY = "float-array";
    private static final String TAG_INT_ARRAY = "int-array";
    private static final String TAG_DOUBLE_ARRAY = "double-array";
    private static final String TAG_SHORT_ARRAY = "short-array";
    private static final String TAG_LONG_ARRAY = "long-array";
    private static final String TAG_BYTE_ARRAY = "byte-array";
    private static final String TAG_CHAR_ARRAY = "char-array";
    private static final String TAG_BOOL_ARRAY = "bool-array";
    private static final String TAG_ARRAY = "array";
    private static final String TAG_ARRAY_LIST = "array_list";
    private static final String TAG_CARRAY_LIST = "carray_list";
    private static final String TAG_HASH_MAP = "hash_map";
    private static final String TAG_LINKED_MAP = "linked_map";
    private static final String TAG_HASH_SET = "hash_set";
    private static final String TAG_LINKED_SET = "linked_set";
    private static final String TAG_ENTRY = "entry";

    private static final String ATTR_NAME = "xs.n";
    private static final String ATTR_ID = "xs.id";
    private static final String ATTR_REF = "xs.ref";
    private static final String ATTR_COUNT = "count";
    private static final String ATTR_TYPE = "type";
    private static final String ATTR_VALUE = "v";
    private static final String ATTR_KEY_TYPE = "keyType";
    private static final String ATTR_FILE_FORMAT_VERSION = "fileFormatVersion";
    private static final String ATTR_UUID = "uuid";
    private static final String ATTR_NOTE = "note";
    private static final String ATTR_RED = "red";
    private static final String ATTR_GREEN = "green";
    private static final String ATTR_BLUE = "blue";
    private static final String ATTR_ALPHA = "alpha";
    private static final String ATTR_M00 = "m00";
    private static final String ATTR_M01 = "m01";
    private static final String ATTR_M02 = "m02";
    private static final String ATTR_M10 = "m10";
    private static final String ATTR_M11 = "m11";
    private static final String ATTR_M12 = "m12";
    private static final String ATTR_WIDTH = "width";
    private static final String ATTR_HEIGHT = "height";
    private static final String ATTR_IDSTR = "idstr";

    private static final String FLOAT_COLOR_VERSION_KEY = "CFloatColor";
    private static final int FLOAT_COLOR_MIN_VERSION = 1;
    private static final float FLOAT_COLOR_DEFAULT_CHANNEL = 1.0f;

    private static final String METHOD_GET_VERSION = hostSymbol("xmlReader.getVersion");
    private static final String METHOD_DESERIALIZE = hostSymbol("cImageResource.deserialize");
    private static final String METHOD_SET_DEBUG_STRING = hostSymbol("guid.setDebugString");
    private static final String FIELD_GUID_UUID = hostSymbol("guid.uuidField");
    private static final String METHOD_INTERNAL_SET_ID_STRING = hostSymbol("id.internalSetIdString");
    private static final String METHOD_SET_ID_STRING = hostSymbol("id.setIdString");

    private static final String KEY_TYPE_STRING = "string";
    private static final String MAP_KEY_NAME = "key";
    private static final String MAP_VALUE_NAME = "value";
    private static final String SUPER_PROP_NAME = "super";
    private static final String PI_IMPORT = "import";
    private static final String PI_VERSION = "version";
    private static final String DEBUG_FILE_NOT_INIT = "not init";
    private static final String ENUM_CUSTOM_VALUE_OF = "customValueOf";
    private static final String ENUM_VALUE_OF = "valueOf";

    private static final long NO_FILE_FORMAT_VERSION = -1L;
    private static final int NO_SEEK_OFFSET = -1;

    private static final ReflectCaches.PerClassCache<HostBinding> HOST_BINDING_CACHE =
            ReflectCaches.perClass(anchorClass -> {
                return HostBinding.resolve(anchorClass.getClassLoader());
            });

    private static final ReflectCaches.PerClassCache<MethodHandle> ENUM_VALUE_OF_CACHE =
            ReflectCaches.perClass(enumType -> {
                return resolveEnumValueOf(enumType);
            });

    private StreamingXmlDeserializeBridge() {}

    /**
     * Attempts streaming XML deserialization directly from {@code xmlBytes}.
     *
     * @param xmlBytes raw UTF-8 {@code main.xml} bytes read from the archive
     * @param archiveReader active Cubism {@code ArchiveReader}
     * @param clientProperty caller-supplied client properties map
     * @param appVersion host application file-format version gate, or negative when disabled
     * @param showNewerVersionDialog whether the host would prompt on newer file versions
     * @return deserialized root object, or {@link #UNHANDLED} to fall back to native JDOM
     */
    public static Object tryDeserialize(
            final byte[] xmlBytes,
            final Object archiveReader,
            final HashMap<String, Object> clientProperty,
            final int appVersion,
            final boolean showNewerVersionDialog) {
        if (xmlBytes == null || archiveReader == null || RuntimeExportScope.isActive()) {
            return UNHANDLED;
        }
        final HostBinding host = HOST_BINDING_CACHE.get(archiveReader.getClass());
        if (!host.available) {
            return UNHANDLED;
        }
        try {
            final HashMap<String, Object> props = clientProperty != null ? clientProperty : new HashMap<>();
            final Object xmlReader = host.newXmlReader.invokeExact(archiveReader, props);
            return deserializeWithReader(xmlBytes, xmlReader, host, appVersion);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            if (isCancelException(failure)) {
                sneakyThrow(failure);
            }
            return UNHANDLED;
        }
    }

    /**
     * Package-private entry point for tests exercising streaming deserialization with an explicit
     * {@code XmlReader} instance.
     */
    static Object deserializeWithReader(
            final byte[] xmlBytes, final Object xmlReader, final HostBinding host, final int appVersion)
            throws Throwable {
        final Session session = new Session(new Utf8XmlPullScanner(xmlBytes), xmlReader, host);
        return session.deserializeDocument(appVersion);
    }

    static HostBinding resolveHostBinding(final ClassLoader loader) {
        return HostBinding.resolve(loader);
    }

    private static ExecutorService getOrCreateFloatParsePool() {
        final ExecutorService existing = floatParsePool;
        if (existing != null) {
            return existing;
        }
        synchronized (StreamingXmlDeserializeBridge.class) {
            if (floatParsePool == null) {
                final int workers = Math.min(
                        MAX_FLOAT_POOL_THREADS,
                        Math.max(MIN_FLOAT_POOL_THREADS, Runtime.getRuntime().availableProcessors() - 1));
                floatParsePool = RuntimeThreads.fixedLane(
                        workers,
                        FLOAT_POOL_QUEUE_CAPACITY,
                        RuntimeThreads.daemonThreads(
                                FLOAT_POOL_THREAD_NAME,
                                RuntimeThreads.contextClassLoader(StreamingXmlDeserializeBridge.class)));
            }
            return floatParsePool;
        }
    }

    private static final class DeferredFloatBatch {
        private final byte[] data;
        private final float[][] targets = new float[FLOAT_BATCH_MAX_ARRAYS][];
        private final int[] starts = new int[FLOAT_BATCH_MAX_ARRAYS];
        private final int[] ends = new int[FLOAT_BATCH_MAX_ARRAYS];
        private int size;
        private int totalFloats;

        DeferredFloatBatch(final byte[] data) {
            this.data = data;
        }

        void add(final float[] dst, final int start, final int end) {
            final int idx = size++;
            targets[idx] = dst;
            starts[idx] = start;
            ends[idx] = end;
            totalFloats += dst.length;
        }

        void run() {
            for (int i = 0; i < size; i++) {
                Utf8XmlPullScanner.parseFloatArraySlice(data, starts[i], ends[i], targets[i]);
            }
        }
    }

    private static boolean isCancelException(final Throwable failure) {
        return CANCEL_EXCEPTION_CLASS.equals(failure.getClass().getName());
    }

    // Type-erased rethrow preserves original checked exceptions from host deserialization.
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneakyThrow(final Throwable failure) throws E {
        throw (E) failure;
    }

    private static MethodHandle resolveEnumValueOf(final Class<?> enumType) {
        Method method = null;
        try {
            method = HostHandleBinder.publicMethod(enumType, ENUM_CUSTOM_VALUE_OF, String.class);
        } catch (final NoSuchMethodException ignored) {
            try {
                method = HostHandleBinder.publicMethod(enumType, ENUM_VALUE_OF, String.class);
            } catch (final NoSuchMethodException ignoredAgain) {
                return null;
            }
        }
        try {
            final MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(enumType, MethodHandles.lookup());
            return lookup.unreflect(method).asType(MethodType.methodType(Object.class, String.class));
        } catch (final IllegalAccessException | RuntimeException ignored) {
            try {
                final Method opened = HostHandleBinder.open(method);
                return MethodHandles.lookup()
                        .unreflect(opened)
                        .asType(MethodType.methodType(Object.class, String.class));
            } catch (final IllegalAccessException | RuntimeException refused) {
                return null;
            }
        }
    }

    /** Per-document streaming deserialization state. */
    private static final class Session {

        private final Utf8XmlPullScanner scanner;
        private final Object xmlReader;
        private final HostBinding host;
        private final Map<String, Object> readObjectRefs;
        private final List<Object> hostPostProcessTasks;
        private final List<Runnable> localPostProcessTasks = new ArrayList<>();
        private final JdomBuilderImpl jdomBuilder;
        private final boolean parallelFloatEnabled =
                Runtime.getRuntime().availableProcessors() >= MIN_FLOAT_POOL_THREADS;
        private DeferredFloatBatch pendingFloatBatch;
        private List<Future<?>> floatParseFutures;

        // Verified host XML reader handles return Map<String, Object> and List<Object>.
        @SuppressWarnings("unchecked")
        Session(final Utf8XmlPullScanner scanner, final Object xmlReader, final HostBinding host) throws Throwable {
            this.scanner = scanner;
            this.xmlReader = xmlReader;
            this.host = host;
            this.readObjectRefs = (Map<String, Object>) host.getReadObjectRefs.invokeExact(xmlReader);
            this.hostPostProcessTasks = (List<Object>) host.getPostProcessTasks.invokeExact(xmlReader);
            this.jdomBuilder = new JdomBuilderImpl(host);
        }

        Object deserializeDocument(final int appVersion) throws Throwable {
            try {
                final Object missingImports = host.newEmptyCArrayList.invokeExact();
                int event = scanner.nextTagOrPi();
                while (event == Utf8XmlPullScanner.EVENT_PI) {
                    processInstruction(scanner.getPiTarget(), scanner.getPiData(), missingImports);
                    event = scanner.nextTagOrPi();
                }
                if (event != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Missing root XML element");
                }
                if (appVersion >= 0) {
                    final String versionAttr = scanner.getAttributeValue(ATTR_FILE_FORMAT_VERSION);
                    final long fileVersion = versionAttr != null
                            ? parseLongOrDefault(versionAttr, NO_FILE_FORMAT_VERSION)
                            : NO_FILE_FORMAT_VERSION;
                    if (fileVersion > (long) appVersion) {
                        return UNHANDLED;
                    }
                }
                if (TAG_ROOT.equals(scanner.getTagName())) {
                    return readStructuredRoot();
                }
                final Object result = deserializeCurrentElement();
                awaitDeferredFloatBatches();
                return result;
            } catch (final Throwable failure) {
                cancelDeferredFloatBatches();
                throw failure;
            }
        }

        private void processInstruction(final String rawTarget, final String rawData, final Object missingImports)
                throws Throwable {
            final String target = rawTarget.trim();
            if (PI_IMPORT.equals(target)) {
                host.parseImport.invokeExact(xmlReader, rawData.trim(), DEBUG_FILE_NOT_INIT, missingImports);
            } else if (PI_VERSION.equals(target)) {
                final Object pi = host.jdomPi.invokeExact(jdomBuilder.factory, rawTarget, rawData);
                host.parseProcessingInstruction.invokeExact(xmlReader, pi, missingImports);
            }
        }

        private Object readStructuredRoot() throws Throwable {
            if (scanner.isEmptyElement()) {
                throw new Utf8XmlPullScanner.StreamingAbortException("Empty <root> element");
            }
            boolean seenShared = false;
            Object mainResult = null;
            boolean seenMain = false;
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    break;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside <root>");
                }
                final String childTag = scanner.getTagName();
                if (TAG_SHARED.equals(childTag)) {
                    readSharedSection();
                    seenShared = true;
                } else if (TAG_MAIN.equals(childTag)) {
                    mainResult = readMainSection();
                    seenMain = true;
                } else {
                    scanner.skipCurrentElementBody();
                }
            }
            if (!seenShared || !seenMain) {
                throw new Utf8XmlPullScanner.StreamingAbortException("Root missing <shared> or <main>");
            }
            awaitDeferredFloatBatches();
            runPostProcessTasks();
            return mainResult;
        }

        private void readSharedSection() throws Throwable {
            if (scanner.isEmptyElement()) {
                return;
            }
            final List<SharedEntry> entries = new ArrayList<>();
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    break;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside <shared>");
                }
                final int startOffset = scanner.getElementStartPos();
                final String id = scanner.getAttributeValue(ATTR_ID);
                if (id == null) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Missing xs.id in <shared> child");
                }
                final String tag = scanner.getTagName();
                final Object leaf = tryReadLeafValue(tag);
                if (leaf != UNHANDLED) {
                    if (leaf != null) {
                        readObjectRefs.put(id, leaf);
                    }
                    continue;
                }
                final Object container = tryCreateContainerInstance(tag);
                if (container != UNHANDLED) {
                    if (container != null) {
                        readObjectRefs.put(id, container);
                        entries.add(new SharedEntry(startOffset, tag, null, container, null, false));
                    }
                    scanner.skipCurrentElementBody();
                    continue;
                }
                final Object serializer = host.findSerializer.invokeExact(xmlReader, tag);
                if (serializer == null) {
                    scanner.skipCurrentElementBody();
                    continue;
                }
                if (host.classSerializerType.isInstance(serializer)) {
                    final Class<?> clazz = (Class<?>) host.getClassByTagName.invokeExact(xmlReader, tag);
                    if (clazz == null) {
                        throw new Utf8XmlPullScanner.StreamingAbortException("Unresolved class for tag: " + tag);
                    }
                    if (clazz.isEnum()) {
                        final Object enumVal = resolveEnumInstance(clazz, scanner.getAttributeValue(ATTR_VALUE));
                        scanner.skipCurrentElementBody();
                        if (enumVal != null) {
                            readObjectRefs.put(id, enumVal);
                        }
                        continue;
                    }
                    final Object instance = DeserializeReflectFastBridge.newInstance(clazz);
                    readObjectRefs.put(id, instance);
                    scanner.skipCurrentElementBody();
                    // Defer JDOM materialization for post-process classes to Pass 2 so only one subtree lives in RAM.
                    final boolean deferJdom = host.postProcessType.isAssignableFrom(clazz);
                    entries.add(new SharedEntry(startOffset, tag, serializer, instance, null, deferJdom));
                } else if (host.customClassSerializerType != null
                        && host.customClassSerializerType.isInstance(serializer)) {
                    final Class<?> clazz = (Class<?>) host.getClassByTagName.invokeExact(xmlReader, tag);
                    if (clazz != null) {
                        final Object fastValue = tryDeserializeCustomValueFast(clazz);
                        if (fastValue != UNHANDLED) {
                            readObjectRefs.put(id, fastValue);
                            continue;
                        }
                        final Object instance = DeserializeReflectFastBridge.newInstance(clazz);
                        readObjectRefs.put(id, instance);
                        scanner.skipCurrentElementBody();
                        entries.add(new SharedEntry(startOffset, tag, serializer, instance, null, true));
                        continue;
                    }
                    final Object elem = scanner.materializeCurrentElement(jdomBuilder);
                    drainDeferredFloatBatchesIfPending();
                    final Object instance = host.serializerCreateInstance.invokeExact(serializer, elem, xmlReader);
                    if (instance != null) {
                        readObjectRefs.put(id, instance);
                        entries.add(new SharedEntry(NO_SEEK_OFFSET, tag, serializer, instance, elem, false));
                    }
                } else {
                    final Object elem = scanner.materializeCurrentElement(jdomBuilder);
                    drainDeferredFloatBatchesIfPending();
                    final Object instance = host.serializerCreateInstance.invokeExact(serializer, elem, xmlReader);
                    if (instance != null) {
                        readObjectRefs.put(id, instance);
                        entries.add(new SharedEntry(NO_SEEK_OFFSET, tag, serializer, instance, elem, false));
                    }
                }
            }

            final int afterSharedPos = scanner.getPos();
            for (final SharedEntry entry : entries) {
                if (entry.materializedElement != null) {
                    drainDeferredFloatBatchesIfPending();
                    host.serializerSetupInstance.invokeExact(
                            entry.serializer, entry.materializedElement, entry.instance, xmlReader);
                    if (host.postProcessType.isInstance(entry.instance)) {
                        drainDeferredFloatBatchesIfPending();
                        host.onDeserialized.invokeExact(entry.instance, entry.materializedElement, xmlReader);
                    }
                } else if (entry.deferJdom) {
                    scanner.seek(entry.startOffset);
                    scanner.readStartTagAtCurrentPos();
                    final Object elem = scanner.materializeCurrentElement(jdomBuilder);
                    drainDeferredFloatBatchesIfPending();
                    host.serializerSetupInstance.invokeExact(entry.serializer, elem, entry.instance, xmlReader);
                    if (host.postProcessType.isInstance(entry.instance)) {
                        drainDeferredFloatBatchesIfPending();
                        host.onDeserialized.invokeExact(entry.instance, elem, xmlReader);
                    }
                } else {
                    scanner.seek(entry.startOffset);
                    scanner.readStartTagAtCurrentPos();
                    if (entry.serializer != null) {
                        populateClassObject(entry.serializer, entry.instance);
                    } else {
                        populateContainerInstance(entry.tag, entry.instance);
                    }
                }
            }
            scanner.seek(afterSharedPos);
        }

        private Object readMainSection() throws Throwable {
            if (scanner.isEmptyElement()) {
                throw new Utf8XmlPullScanner.StreamingAbortException("Empty <main> element");
            }
            final int firstChild = scanner.nextChildOrEnd();
            if (firstChild != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                throw new Utf8XmlPullScanner.StreamingAbortException("Missing root object inside <main>");
            }
            final Object result = deserializeCurrentElement();
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    return result;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside <main>");
                }
                scanner.skipCurrentElementBody();
            }
        }

        private void runPostProcessTasks() {
            for (final Runnable task : localPostProcessTasks) {
                try {
                    task.run();
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failure.printStackTrace();
                }
            }
            for (final Object fn : hostPostProcessTasks) {
                try {
                    host.function0Invoke.invokeExact(fn);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    failure.printStackTrace();
                }
            }
        }

        private Object deserializeCurrentElement() throws Throwable {
            final String tag = scanner.getTagName();
            if (TAG_NULL.equals(tag)) {
                scanner.skipCurrentElementBody();
                return null;
            }
            final String refId = scanner.getAttributeValue(ATTR_REF);
            if (refId != null) {
                scanner.skipCurrentElementBody();
                final Object existing = readObjectRefs.get(refId);
                if (existing == null) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unresolved xs.ref: " + refId);
                }
                return existing;
            }
            final Object leaf = tryReadLeafValue(tag);
            if (leaf != UNHANDLED) {
                return leaf;
            }
            final Object container = tryCreateContainerInstance(tag);
            if (container != UNHANDLED) {
                if (container != null) {
                    populateContainerInstance(tag, container);
                } else {
                    scanner.skipCurrentElementBody();
                }
                return container;
            }
            final Object serializer = host.findSerializer.invokeExact(xmlReader, tag);
            if (serializer == null) {
                scanner.skipCurrentElementBody();
                return null;
            }
            if (host.classSerializerType.isInstance(serializer)) {
                final Class<?> clazz = (Class<?>) host.getClassByTagName.invokeExact(xmlReader, tag);
                if (clazz == null) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unresolved class for tag: " + tag);
                }
                if (clazz.isEnum()) {
                    final Object enumVal = resolveEnumInstance(clazz, scanner.getAttributeValue(ATTR_VALUE));
                    scanner.skipCurrentElementBody();
                    return enumVal;
                }
                if (host.postProcessType.isAssignableFrom(clazz)) {
                    return deserializeViaLocalJdom(serializer);
                }
                final Object instance = DeserializeReflectFastBridge.newInstance(clazz);
                populateClassObject(serializer, instance);
                return instance;
            }
            if (host.customClassSerializerType != null && host.customClassSerializerType.isInstance(serializer)) {
                final Class<?> clazz = (Class<?>) host.getClassByTagName.invokeExact(xmlReader, tag);
                if (clazz != null) {
                    final Object fastValue = tryDeserializeCustomValueFast(clazz);
                    if (fastValue != UNHANDLED) {
                        return fastValue;
                    }
                }
            }
            return deserializeViaLocalJdom(serializer);
        }

        private Object tryDeserializeCustomValueFast(final Class<?> clazz) throws Throwable {
            // Require empty elements so any <super> or nested custom children defer to JDOM.
            if (!scanner.isEmptyElement()) {
                return UNHANDLED;
            }
            final CustomFastDescriptor desc = host.getCustomFastDescriptor(clazz);
            switch (desc.kind) {
                case NONE:
                    return UNHANDLED;
                case GUID:
                    return tryDeserializeGuidFast(clazz, desc);
                case FLOAT_COLOR:
                    return tryDeserializeFloatColorFast();
                case AFFINE:
                    return tryDeserializeAffineFast();
                case SIZE:
                    return tryDeserializeSizeFast();
                case ID:
                    return tryDeserializeIdFast(clazz);
                default:
                    return UNHANDLED;
            }
        }

        private Object tryDeserializeGuidFast(final Class<?> clazz, final CustomFastDescriptor desc) throws Throwable {
            final String uuidStr = scanner.getAttributeValue(ATTR_UUID);
            final String note = scanner.getAttributeValue(ATTR_NOTE);
            // Host Guid.deserialize_forSubClass rejects null uuid or null note via Kotlin Intrinsics.
            if (uuidStr == null || note == null) {
                return UNHANDLED;
            }
            final UUID uuid;
            try {
                uuid = Utf8XmlPullScanner.parseUuidFast(uuidStr);
            } catch (final IllegalArgumentException ignored) {
                return UNHANDLED;
            }
            final Object instance;
            if (desc.guidUuidCtor != null) {
                instance = desc.guidUuidCtor.invokeExact(uuid);
            } else {
                instance = DeserializeReflectFastBridge.newInstance(clazz);
                host.guidSetUuid.invokeExact(instance, uuid);
            }
            host.guidSetDebugString.invokeExact(instance, note);
            return instance;
        }

        private Object tryDeserializeFloatColorFast() throws Throwable {
            final Integer version = (Integer) host.getVersion.invokeExact(xmlReader, FLOAT_COLOR_VERSION_KEY);
            if (version != null && version.intValue() < FLOAT_COLOR_MIN_VERSION) {
                return UNHANDLED;
            }
            final String redAttr = scanner.getAttributeValue(ATTR_RED);
            final String greenAttr = scanner.getAttributeValue(ATTR_GREEN);
            final String blueAttr = scanner.getAttributeValue(ATTR_BLUE);
            final String alphaAttr = scanner.getAttributeValue(ATTR_ALPHA);
            final float r;
            final float g;
            final float b;
            final float a;
            try {
                r = redAttr != null ? Float.parseFloat(redAttr) : FLOAT_COLOR_DEFAULT_CHANNEL;
                g = greenAttr != null ? Float.parseFloat(greenAttr) : FLOAT_COLOR_DEFAULT_CHANNEL;
                b = blueAttr != null ? Float.parseFloat(blueAttr) : FLOAT_COLOR_DEFAULT_CHANNEL;
                a = alphaAttr != null ? Float.parseFloat(alphaAttr) : FLOAT_COLOR_DEFAULT_CHANNEL;
            } catch (final NumberFormatException ignored) {
                return UNHANDLED;
            }
            return host.newFloatColor4.invokeExact(r, g, b, a);
        }

        private Object tryDeserializeAffineFast() throws Throwable {
            final String s00 = scanner.getAttributeValue(ATTR_M00);
            final String s01 = scanner.getAttributeValue(ATTR_M01);
            final String s02 = scanner.getAttributeValue(ATTR_M02);
            final String s10 = scanner.getAttributeValue(ATTR_M10);
            final String s11 = scanner.getAttributeValue(ATTR_M11);
            final String s12 = scanner.getAttributeValue(ATTR_M12);
            if (s00 == null || s01 == null || s02 == null || s10 == null || s11 == null || s12 == null) {
                return UNHANDLED;
            }
            final float m00;
            final float m01;
            final float m02;
            final float m10;
            final float m11;
            final float m12;
            try {
                m00 = Float.parseFloat(s00);
                m01 = Float.parseFloat(s01);
                m02 = Float.parseFloat(s02);
                m10 = Float.parseFloat(s10);
                m11 = Float.parseFloat(s11);
                m12 = Float.parseFloat(s12);
            } catch (final NumberFormatException ignored) {
                return UNHANDLED;
            }
            final Object instance = host.newAffine.invokeExact();
            ((AffineTransform) instance).setTransform(m00, m10, m01, m11, m02, m12);
            return instance;
        }

        private Object tryDeserializeSizeFast() throws Throwable {
            final String widthAttr = scanner.getAttributeValue(ATTR_WIDTH);
            final String heightAttr = scanner.getAttributeValue(ATTR_HEIGHT);
            if (widthAttr == null || heightAttr == null) {
                return UNHANDLED;
            }
            final int width;
            final int height;
            try {
                width = Integer.parseInt(widthAttr);
                height = Integer.parseInt(heightAttr);
            } catch (final NumberFormatException ignored) {
                return UNHANDLED;
            }
            return host.newSize2.invokeExact(width, height);
        }

        private Object tryDeserializeIdFast(final Class<?> clazz) throws Throwable {
            final String idstr = scanner.getAttributeValue(ATTR_IDSTR);
            if (idstr == null) {
                return UNHANDLED;
            }
            final Object instance = DeserializeReflectFastBridge.newInstance(clazz);
            host.idSetIdString.invokeExact(instance, idstr);
            return instance;
        }

        private Object deserializeViaLocalJdom(final Object serializer) throws Throwable {
            final Object elem = scanner.materializeCurrentElement(jdomBuilder);
            drainDeferredFloatBatchesIfPending();
            final Object instance = host.serializerCreateInstance.invokeExact(serializer, elem, xmlReader);
            if (instance != null) {
                drainDeferredFloatBatchesIfPending();
                host.serializerSetupInstance.invokeExact(serializer, elem, instance, xmlReader);
                if (host.postProcessType.isInstance(instance)) {
                    drainDeferredFloatBatchesIfPending();
                    host.onDeserialized.invokeExact(instance, elem, xmlReader);
                }
            }
            return instance;
        }

        private float[] readFloatArrayPossiblyDeferred(final int count) {
            if (!parallelFloatEnabled || count < PARALLEL_FLOAT_MIN_COUNT || scanner.isEmptyElement()) {
                return scanner.readFloatArray(count);
            }
            final int textStart = scanner.getPos();
            final int textEnd = scanner.trySkipSimpleTextBody();
            if (textEnd < 0) {
                return scanner.readFloatArray(count);
            }
            final float[] dst = new float[count];
            DeferredFloatBatch batch = pendingFloatBatch;
            if (batch == null) {
                batch = new DeferredFloatBatch(scanner.rawBytes());
                pendingFloatBatch = batch;
            }
            batch.add(dst, textStart, textEnd);
            if (batch.size >= FLOAT_BATCH_MAX_ARRAYS || batch.totalFloats >= FLOAT_BATCH_TARGET_FLOATS) {
                submitFloatBatch(batch);
                pendingFloatBatch = null;
            }
            return dst;
        }

        private void submitFloatBatch(final DeferredFloatBatch batch) {
            final ExecutorService pool = getOrCreateFloatParsePool();
            try {
                final Future<?> future = pool.submit(batch::run);
                if (floatParseFutures == null) {
                    floatParseFutures = new ArrayList<>();
                }
                floatParseFutures.add(future);
            } catch (final RejectedExecutionException rejected) {
                batch.run();
            }
        }

        private void drainDeferredFloatBatchesIfPending() {
            if (pendingFloatBatch != null || (floatParseFutures != null && !floatParseFutures.isEmpty())) {
                awaitDeferredFloatBatches();
            }
        }

        private void awaitDeferredFloatBatches() {
            final DeferredFloatBatch tail = pendingFloatBatch;
            pendingFloatBatch = null;
            if (tail != null) {
                try {
                    tail.run();
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (failure instanceof Utf8XmlPullScanner.StreamingAbortException abort) {
                        throw abort;
                    }
                    throw new Utf8XmlPullScanner.StreamingAbortException("Deferred float[] parse failed");
                }
            }
            final List<Future<?>> futures = floatParseFutures;
            if (futures == null || futures.isEmpty()) {
                return;
            }
            floatParseFutures = null;
            Throwable firstFailure = null;
            boolean interrupted = false;
            for (final Future<?> future : futures) {
                while (true) {
                    try {
                        future.get();
                        break;
                    } catch (final InterruptedException e) {
                        interrupted = true;
                    } catch (final ExecutionException e) {
                        if (firstFailure == null) {
                            firstFailure = e.getCause() != null ? e.getCause() : e;
                        }
                        break;
                    }
                }
            }
            if (interrupted) {
                Thread.currentThread().interrupt();
                if (firstFailure == null) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Interrupted during parallel float[] parse");
                }
            }
            if (firstFailure != null) {
                FatalErrors.rethrowIfFatal(firstFailure);
                if (firstFailure instanceof Utf8XmlPullScanner.StreamingAbortException abort) {
                    throw abort;
                }
                throw new Utf8XmlPullScanner.StreamingAbortException("Parallel float[] parse failed");
            }
        }

        private void cancelDeferredFloatBatches() {
            pendingFloatBatch = null;
            final List<Future<?>> futures = floatParseFutures;
            if (futures == null) {
                return;
            }
            floatParseFutures = null;
            for (final Future<?> future : futures) {
                future.cancel(true);
            }
        }

        private Object tryReadLeafValue(final String tag) {
            switch (tag) {
                case TAG_STRING:
                    return scanner.readElementText();
                case TAG_INT:
                    return Integer.valueOf(Integer.parseInt(scanner.readElementText()));
                case TAG_FLOAT:
                    return Float.valueOf(Float.parseFloat(scanner.readElementText()));
                case TAG_DOUBLE:
                    return Double.valueOf(Double.parseDouble(scanner.readElementText()));
                case TAG_LONG:
                    return Long.valueOf(Long.parseLong(scanner.readElementText()));
                case TAG_BOOL:
                    return Boolean.valueOf(Boolean.parseBoolean(scanner.readElementText()));
                case TAG_SHORT:
                    return Short.valueOf(Short.parseShort(scanner.readElementText()));
                case TAG_BYTE:
                    return Byte.valueOf(Byte.parseByte(scanner.readElementText()));
                case TAG_CHAR:
                    return Character.valueOf(scanner.readElementText().charAt(0));
                case TAG_FILE:
                    return new File(scanner.readElementText());
                case TAG_FLOAT_ARRAY:
                    return readFloatArrayPossiblyDeferred(parseCountAttr());
                case TAG_INT_ARRAY:
                    return scanner.readIntArray(parseCountAttr());
                case TAG_DOUBLE_ARRAY:
                    return scanner.readDoubleArray(parseCountAttr());
                case TAG_SHORT_ARRAY:
                    return scanner.readShortArray(parseCountAttr());
                case TAG_LONG_ARRAY:
                    return scanner.readLongArray(parseCountAttr());
                case TAG_BYTE_ARRAY:
                    return scanner.readByteArray(parseCountAttr());
                case TAG_CHAR_ARRAY:
                    return scanner.readCharArray(parseCountAttr());
                case TAG_BOOL_ARRAY:
                    return scanner.readBoolArray(parseCountAttr());
                default:
                    return UNHANDLED;
            }
        }

        private Object tryCreateContainerInstance(final String tag) throws Throwable {
            switch (tag) {
                case TAG_ARRAY_LIST:
                    return new ArrayList<>(parseCountAttr());
                case TAG_CARRAY_LIST:
                    return host.newSizedCArrayList.invokeExact(parseCountAttr());
                case TAG_HASH_MAP:
                    return new HashMap<>(parseCountAttr());
                case TAG_LINKED_MAP:
                    return new LinkedHashMap<>(parseCountAttr());
                case TAG_HASH_SET:
                    return new HashSet<>(parseCountAttr());
                case TAG_LINKED_SET:
                    return new LinkedHashSet<>(parseCountAttr());
                case TAG_ARRAY: {
                    final int count = parseCountAttr();
                    final String typeName = scanner.getAttributeValue(ATTR_TYPE);
                    if (typeName == null) {
                        throw new Utf8XmlPullScanner.StreamingAbortException("Missing type attribute on <array>");
                    }
                    final Class<?> componentType = (Class<?>) host.getClassByTagName.invokeExact(xmlReader, typeName);
                    if (componentType == null) {
                        throw new Utf8XmlPullScanner.StreamingAbortException("Unresolved array type: " + typeName);
                    }
                    return Array.newInstance(componentType, count);
                }
                default:
                    return UNHANDLED;
            }
        }

        // XML container tags select the verified host Collection/Map type before mutation.
        @SuppressWarnings("unchecked")
        private void populateContainerInstance(final String tag, final Object container) throws Throwable {
            if (scanner.isEmptyElement()) {
                return;
            }
            switch (tag) {
                case TAG_ARRAY_LIST:
                case TAG_CARRAY_LIST:
                    populateList((List<Object>) container);
                    return;
                case TAG_HASH_MAP:
                case TAG_LINKED_MAP:
                    populateMap((Map<Object, Object>) container);
                    return;
                case TAG_HASH_SET:
                case TAG_LINKED_SET:
                    populateSet((Set<Object>) container);
                    return;
                case TAG_ARRAY:
                    populateObjectArray(container);
                    return;
                default:
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unknown container tag: " + tag);
            }
        }

        private void populateList(final List<Object> list) throws Throwable {
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    return;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside list");
                }
                final String childId = scanner.getAttributeValue(ATTR_ID);
                final Object item = deserializeCurrentElement();
                if (childId != null && item != null) {
                    readObjectRefs.put(childId, item);
                }
                if (item != null) {
                    list.add(item);
                }
            }
        }

        private void populateMap(final Map<Object, Object> map) throws Throwable {
            final boolean stringKeyed = KEY_TYPE_STRING.equals(scanner.getAttributeValue(ATTR_KEY_TYPE));
            if (stringKeyed) {
                while (true) {
                    final int ev = scanner.nextChildOrEnd();
                    if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                        return;
                    }
                    if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                        throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside string map");
                    }
                    final String key = scanner.getAttributeValue(ATTR_NAME);
                    final Object val = deserializeCurrentElement();
                    map.put(key, val);
                }
            }
            final List<Object> deferredKeys = new ArrayList<>();
            final List<Object> deferredValues = new ArrayList<>();
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    break;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside object map");
                }
                if (!TAG_ENTRY.equals(scanner.getTagName())) {
                    scanner.skipCurrentElementBody();
                    continue;
                }
                Object entryKey = null;
                Object entryVal = null;
                if (!scanner.isEmptyElement()) {
                    while (true) {
                        final int entryEv = scanner.nextChildOrEnd();
                        if (entryEv == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                            break;
                        }
                        if (entryEv != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                            throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside map <entry>");
                        }
                        final String fieldName = scanner.getAttributeValue(ATTR_NAME);
                        if (MAP_KEY_NAME.equals(fieldName)) {
                            entryKey = deserializeCurrentElement();
                        } else if (MAP_VALUE_NAME.equals(fieldName)) {
                            entryVal = deserializeCurrentElement();
                        } else {
                            scanner.skipCurrentElementBody();
                        }
                    }
                }
                if (entryKey == null) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Null map entry key");
                }
                deferredKeys.add(entryKey);
                deferredValues.add(entryVal);
            }
            localPostProcessTasks.add(() -> {
                for (int i = 0; i < deferredKeys.size(); i++) {
                    map.put(deferredKeys.get(i), deferredValues.get(i));
                }
            });
        }

        private void populateSet(final Set<Object> set) throws Throwable {
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    return;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside set");
                }
                final Object item = deserializeCurrentElement();
                if (item != null) {
                    set.add(item);
                }
            }
        }

        private void populateObjectArray(final Object array) throws Throwable {
            int index = 0;
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    return;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside object array");
                }
                final Object item = deserializeCurrentElement();
                Array.set(array, index++, item);
            }
        }

        // Verified host class-serializer handle returns Map<String, Object> of property descriptors.
        @SuppressWarnings("unchecked")
        private void populateClassObject(final Object classSerializer, final Object target) throws Throwable {
            if (scanner.isEmptyElement()) {
                return;
            }
            final Map<String, Object> propMap = (Map<String, Object>) host.getPropertyMap.invokeExact(classSerializer);
            while (true) {
                final int ev = scanner.nextChildOrEnd();
                if (ev == Utf8XmlPullScanner.EVENT_END_ELEMENT) {
                    return;
                }
                if (ev != Utf8XmlPullScanner.EVENT_START_ELEMENT) {
                    throw new Utf8XmlPullScanner.StreamingAbortException("Unexpected EOF inside class object");
                }
                final String propName = scanner.getAttributeValue(ATTR_NAME);
                if (SUPER_PROP_NAME.equals(propName)) {
                    final String superTag = scanner.getTagName();
                    final Class<?> superClass = (Class<?>) host.getClassByTagName.invokeExact(xmlReader, superTag);
                    if (superClass == null) {
                        throw new Utf8XmlPullScanner.StreamingAbortException("Unresolved super class: " + superTag);
                    }
                    final Object superSerializer = host.findOrBuildObjectSerializer.invokeExact(
                            host.serializeManagerInstance, superClass, xmlReader);
                    if (superSerializer == null) {
                        scanner.skipCurrentElementBody();
                    } else if (host.classSerializerType.isInstance(superSerializer)) {
                        populateClassObject(superSerializer, target);
                    } else {
                        final Object superElem = scanner.materializeCurrentElement(jdomBuilder);
                        drainDeferredFloatBatchesIfPending();
                        host.serializerSetupInstance.invokeExact(superSerializer, superElem, target, xmlReader);
                    }
                    continue;
                }
                final Object propertySet = propName != null ? propMap.get(propName) : null;
                if (propertySet == null) {
                    scanner.skipCurrentElementBody();
                    continue;
                }
                try {
                    assignProperty(propertySet, target);
                } catch (final Utf8XmlPullScanner.StreamingAbortException abort) {
                    throw abort;
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    if (isCancelException(failure)) {
                        throw failure;
                    }
                    failure.printStackTrace();
                }
            }
        }

        private void assignProperty(final Object propertySet, final Object target) throws Throwable {
            final Object kProperty = host.getProperty.invokeExact(propertySet);
            final Field backingField = (Field) host.getBackingField.invokeExact(propertySet);
            if (kProperty != null && host.kMutableProperty1Type.isInstance(kProperty)) {
                final Object value = deserializeCurrentElement();
                if (DeserializeReflectFastBridge.invokesHostSetter(propertySet, kProperty, backingField)) {
                    drainDeferredFloatBatchesIfPending();
                }
                if (!DeserializeReflectFastBridge.trySetMutableProperty(
                        propertySet, kProperty, backingField, target, value)) {
                    drainDeferredFloatBatchesIfPending();
                    invokeKotlinSetterFallback(kProperty, target, value);
                }
                return;
            }
            if (backingField != null) {
                final Object value = deserializeCurrentElement();
                if (!DeserializeReflectFastBridge.trySetBackingField(propertySet, backingField, target, value)) {
                    final Field opened = HostHandleBinder.open(backingField);
                    opened.set(target, value);
                }
                return;
            }
            scanner.skipCurrentElementBody();
        }

        private void invokeKotlinSetterFallback(final Object kProperty, final Object target, final Object value)
                throws Throwable {
            if (host.kCallableSetAccessible != null) {
                host.kCallableSetAccessible.invokeExact(kProperty, true);
            }
            final Object setter = host.kMutableGetSetter.invokeExact(kProperty);
            host.kCallableCall.invokeExact(setter, new Object[] {target, value});
        }

        private Object resolveEnumInstance(final Class<?> enumType, final String enumName) throws Throwable {
            final MethodHandle handle = ENUM_VALUE_OF_CACHE.get(enumType);
            if (handle == null) {
                throw new Utf8XmlPullScanner.StreamingAbortException("No valueOf method on enum " + enumType.getName());
            }
            return handle.invokeExact(enumName);
        }

        private int parseCountAttr() {
            final String raw = scanner.getAttributeValue(ATTR_COUNT);
            if (raw == null) {
                throw new Utf8XmlPullScanner.StreamingAbortException("Missing count attribute");
            }
            return Integer.parseInt(raw);
        }

        private static long parseLongOrDefault(final String raw, final long fallback) {
            try {
                return Long.parseLong(raw);
            } catch (final NumberFormatException ignored) {
                return fallback;
            }
        }
    }

    private static final class SharedEntry {
        final int startOffset;
        final String tag;
        final Object serializer;
        final Object instance;
        final Object materializedElement;
        final boolean deferJdom;

        SharedEntry(
                final int startOffset,
                final String tag,
                final Object serializer,
                final Object instance,
                final Object materializedElement,
                final boolean deferJdom) {
            this.startOffset = startOffset;
            this.tag = tag;
            this.serializer = serializer;
            this.instance = instance;
            this.materializedElement = materializedElement;
            this.deferJdom = deferJdom;
        }
    }

    enum CustomFastKind {
        NONE,
        GUID,
        FLOAT_COLOR,
        AFFINE,
        SIZE,
        ID
    }

    static final class CustomFastDescriptor {
        static final CustomFastDescriptor NONE = new CustomFastDescriptor(CustomFastKind.NONE, null);

        final CustomFastKind kind;
        final MethodHandle guidUuidCtor;

        CustomFastDescriptor(final CustomFastKind kind, final MethodHandle guidUuidCtor) {
            this.kind = kind;
            this.guidUuidCtor = guidUuidCtor;
        }
    }

    private static final class JdomBuilderImpl implements Utf8XmlPullScanner.JdomSubtreeBuilder {

        private final HostBinding host;
        final Object factory;

        JdomBuilderImpl(final HostBinding host) throws Throwable {
            this.host = host;
            this.factory = host.newUncheckedJdomFactory.invokeExact();
        }

        @Override
        public Object newElement(final String name) throws Throwable {
            return host.jdomElement.invokeExact(factory, name);
        }

        @Override
        public void addAttribute(final Object element, final String name, final String value) throws Throwable {
            final Object attr = host.jdomAttribute.invokeExact(factory, name, value);
            host.jdomSetAttribute.invokeExact(factory, element, attr);
        }

        @Override
        public void addText(final Object element, final String text) throws Throwable {
            final Object textNode = host.jdomText.invokeExact(factory, text);
            host.jdomAddContent.invokeExact(factory, element, textNode);
        }

        @Override
        public void addCdata(final Object element, final String text) throws Throwable {
            final Object cdataNode = host.jdomCdata.invokeExact(factory, text);
            host.jdomAddContent.invokeExact(factory, element, cdataNode);
        }

        @Override
        public void addProcessingInstruction(final Object element, final String target, final String data)
                throws Throwable {
            final Object pi = host.jdomPi.invokeExact(factory, target, data);
            host.jdomAddContent.invokeExact(factory, element, pi);
        }

        @Override
        public void addChild(final Object parent, final Object child) throws Throwable {
            host.jdomAddContent.invokeExact(factory, parent, child);
        }
    }

    /** Cached host reflective bindings anchored per host {@link ClassLoader}. */
    static final class HostBinding {

        static final HostBinding UNAVAILABLE = new HostBinding(null);

        final boolean available;
        final Throwable resolutionFailure;
        final Class<?> classSerializerType;
        final Class<?> customClassSerializerType;
        final Class<?> postProcessType;
        final Class<?> kMutableProperty1Type;
        final Class<?> jdomElementType;
        final Class<?> xmlReaderType;
        final Class<?> guidType;
        final Class<?> floatColorType;
        final Class<?> affineType;
        final Class<?> sizeType;
        final Class<?> idType;
        final Object serializeManagerInstance;

        final MethodHandle newXmlReader;
        final MethodHandle parseProcessingInstruction;
        final MethodHandle parseImport;
        final MethodHandle findSerializer;
        final MethodHandle getClassByTagName;
        final MethodHandle getVersion;
        final MethodHandle getReadObjectRefs;
        final MethodHandle getPostProcessTasks;
        final MethodHandle findOrBuildObjectSerializer;
        final MethodHandle getPropertyMap;
        final MethodHandle getProperty;
        final MethodHandle getBackingField;
        final MethodHandle serializerCreateInstance;
        final MethodHandle serializerSetupInstance;
        final MethodHandle onDeserialized;
        final MethodHandle newEmptyCArrayList;
        final MethodHandle newSizedCArrayList;
        final MethodHandle newUncheckedJdomFactory;
        final MethodHandle jdomElement;
        final MethodHandle jdomAttribute;
        final MethodHandle jdomText;
        final MethodHandle jdomCdata;
        final MethodHandle jdomPi;
        final MethodHandle jdomAddContent;
        final MethodHandle jdomSetAttribute;
        final MethodHandle function0Invoke;
        final MethodHandle kMutableGetSetter;
        final MethodHandle kCallableCall;
        final MethodHandle kCallableSetAccessible;
        final MethodHandle guidSetUuid;
        final MethodHandle guidSetDebugString;
        final MethodHandle newFloatColor4;
        final MethodHandle newAffine;
        final MethodHandle newSize2;
        final MethodHandle idSetIdString;
        private final ConcurrentHashMap<Class<?>, CustomFastDescriptor> customFastDescriptors =
                new ConcurrentHashMap<>();

        private HostBinding(final Throwable resolutionFailure) {
            this.available = false;
            this.resolutionFailure = resolutionFailure;
            this.classSerializerType = null;
            this.customClassSerializerType = null;
            this.postProcessType = null;
            this.kMutableProperty1Type = null;
            this.jdomElementType = null;
            this.xmlReaderType = null;
            this.guidType = null;
            this.floatColorType = null;
            this.affineType = null;
            this.sizeType = null;
            this.idType = null;
            this.serializeManagerInstance = null;
            this.newXmlReader = null;
            this.parseProcessingInstruction = null;
            this.parseImport = null;
            this.findSerializer = null;
            this.getClassByTagName = null;
            this.getVersion = null;
            this.getReadObjectRefs = null;
            this.getPostProcessTasks = null;
            this.findOrBuildObjectSerializer = null;
            this.getPropertyMap = null;
            this.getProperty = null;
            this.getBackingField = null;
            this.serializerCreateInstance = null;
            this.serializerSetupInstance = null;
            this.onDeserialized = null;
            this.newEmptyCArrayList = null;
            this.newSizedCArrayList = null;
            this.newUncheckedJdomFactory = null;
            this.jdomElement = null;
            this.jdomAttribute = null;
            this.jdomText = null;
            this.jdomCdata = null;
            this.jdomPi = null;
            this.jdomAddContent = null;
            this.jdomSetAttribute = null;
            this.function0Invoke = null;
            this.kMutableGetSetter = null;
            this.kCallableCall = null;
            this.kCallableSetAccessible = null;
            this.guidSetUuid = null;
            this.guidSetDebugString = null;
            this.newFloatColor4 = null;
            this.newAffine = null;
            this.newSize2 = null;
            this.idSetIdString = null;
        }

        private HostBinding(
                final Class<?> classSerializerType,
                final Class<?> customClassSerializerType,
                final Class<?> postProcessType,
                final Class<?> kMutableProperty1Type,
                final Class<?> jdomElementType,
                final Class<?> xmlReaderType,
                final Class<?> guidType,
                final Class<?> floatColorType,
                final Class<?> affineType,
                final Class<?> sizeType,
                final Class<?> idType,
                final Object serializeManagerInstance,
                final MethodHandle newXmlReader,
                final MethodHandle parseProcessingInstruction,
                final MethodHandle parseImport,
                final MethodHandle findSerializer,
                final MethodHandle getClassByTagName,
                final MethodHandle getVersion,
                final MethodHandle getReadObjectRefs,
                final MethodHandle getPostProcessTasks,
                final MethodHandle findOrBuildObjectSerializer,
                final MethodHandle getPropertyMap,
                final MethodHandle getProperty,
                final MethodHandle getBackingField,
                final MethodHandle serializerCreateInstance,
                final MethodHandle serializerSetupInstance,
                final MethodHandle onDeserialized,
                final MethodHandle newEmptyCArrayList,
                final MethodHandle newSizedCArrayList,
                final MethodHandle newUncheckedJdomFactory,
                final MethodHandle jdomElement,
                final MethodHandle jdomAttribute,
                final MethodHandle jdomText,
                final MethodHandle jdomCdata,
                final MethodHandle jdomPi,
                final MethodHandle jdomAddContent,
                final MethodHandle jdomSetAttribute,
                final MethodHandle function0Invoke,
                final MethodHandle kMutableGetSetter,
                final MethodHandle kCallableCall,
                final MethodHandle kCallableSetAccessible,
                final MethodHandle guidSetUuid,
                final MethodHandle guidSetDebugString,
                final MethodHandle newFloatColor4,
                final MethodHandle newAffine,
                final MethodHandle newSize2,
                final MethodHandle idSetIdString) {
            this.available = true;
            this.resolutionFailure = null;
            this.classSerializerType = classSerializerType;
            this.customClassSerializerType = customClassSerializerType;
            this.postProcessType = postProcessType;
            this.kMutableProperty1Type = kMutableProperty1Type;
            this.jdomElementType = jdomElementType;
            this.xmlReaderType = xmlReaderType;
            this.guidType = guidType;
            this.floatColorType = floatColorType;
            this.affineType = affineType;
            this.sizeType = sizeType;
            this.idType = idType;
            this.serializeManagerInstance = serializeManagerInstance;
            this.newXmlReader = newXmlReader;
            this.parseProcessingInstruction = parseProcessingInstruction;
            this.parseImport = parseImport;
            this.findSerializer = findSerializer;
            this.getClassByTagName = getClassByTagName;
            this.getVersion = getVersion;
            this.getReadObjectRefs = getReadObjectRefs;
            this.getPostProcessTasks = getPostProcessTasks;
            this.findOrBuildObjectSerializer = findOrBuildObjectSerializer;
            this.getPropertyMap = getPropertyMap;
            this.getProperty = getProperty;
            this.getBackingField = getBackingField;
            this.serializerCreateInstance = serializerCreateInstance;
            this.serializerSetupInstance = serializerSetupInstance;
            this.onDeserialized = onDeserialized;
            this.newEmptyCArrayList = newEmptyCArrayList;
            this.newSizedCArrayList = newSizedCArrayList;
            this.newUncheckedJdomFactory = newUncheckedJdomFactory;
            this.jdomElement = jdomElement;
            this.jdomAttribute = jdomAttribute;
            this.jdomText = jdomText;
            this.jdomCdata = jdomCdata;
            this.jdomPi = jdomPi;
            this.jdomAddContent = jdomAddContent;
            this.jdomSetAttribute = jdomSetAttribute;
            this.function0Invoke = function0Invoke;
            this.kMutableGetSetter = kMutableGetSetter;
            this.kCallableCall = kCallableCall;
            this.kCallableSetAccessible = kCallableSetAccessible;
            this.guidSetUuid = guidSetUuid;
            this.guidSetDebugString = guidSetDebugString;
            this.newFloatColor4 = newFloatColor4;
            this.newAffine = newAffine;
            this.newSize2 = newSize2;
            this.idSetIdString = idSetIdString;
        }

        CustomFastDescriptor getCustomFastDescriptor(final Class<?> clazz) {
            final CustomFastDescriptor cached = customFastDescriptors.get(clazz);
            if (cached != null) {
                return cached;
            }
            final CustomFastDescriptor computed = computeCustomFastDescriptor(clazz);
            final CustomFastDescriptor existing = customFastDescriptors.putIfAbsent(clazz, computed);
            return existing != null ? existing : computed;
        }

        private CustomFastDescriptor computeCustomFastDescriptor(final Class<?> clazz) {
            if (clazz == null || postProcessType.isAssignableFrom(clazz) || Modifier.isAbstract(clazz.getModifiers())) {
                return CustomFastDescriptor.NONE;
            }
            if (clazz == floatColorType && newFloatColor4 != null && getVersion != null) {
                return new CustomFastDescriptor(CustomFastKind.FLOAT_COLOR, null);
            }
            if (clazz == affineType && newAffine != null && AffineTransform.class.isAssignableFrom(clazz)) {
                return new CustomFastDescriptor(CustomFastKind.AFFINE, null);
            }
            if (clazz == sizeType && newSize2 != null) {
                return new CustomFastDescriptor(CustomFastKind.SIZE, null);
            }
            if (guidType != null
                    && guidType.isAssignableFrom(clazz)
                    && guidSetDebugString != null
                    && !EXCLUDED_GUID_CLASS.equals(clazz.getName())
                    && hasDeclaredDeserialize(clazz, jdomElementType, xmlReaderType)) {
                final MethodHandle uuidCtor = resolveOptionalUuidCtor(clazz);
                if (uuidCtor != null || guidSetUuid != null) {
                    return new CustomFastDescriptor(CustomFastKind.GUID, uuidCtor);
                }
            }
            if (idType != null
                    && idType.isAssignableFrom(clazz)
                    && idSetIdString != null
                    && !EXCLUDED_ID_CLASS.equals(clazz.getName())
                    && hasDeclaredDeserialize(clazz, jdomElementType, xmlReaderType)) {
                return new CustomFastDescriptor(CustomFastKind.ID, null);
            }
            return CustomFastDescriptor.NONE;
        }

        private static boolean hasDeclaredDeserialize(
                final Class<?> clazz, final Class<?> elemType, final Class<?> readerType) {
            try {
                return HostHandleBinder.declaredMethodMember(clazz, METHOD_DESERIALIZE, elemType, readerType) != null;
            } catch (final NoSuchMethodException ignored) {
                return false;
            }
        }

        private static MethodHandle resolveOptionalUuidCtor(final Class<?> clazz) {
            try {
                final Constructor<?> ctor = HostHandleBinder.publicConstructor(clazz, UUID.class);
                return MethodHandles.lookup()
                        .unreflectConstructor(ctor)
                        .asType(MethodType.methodType(Object.class, UUID.class));
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return null;
            }
        }

        static HostBinding resolve(final ClassLoader loader) {
            try {
                final Class<?> xmlReaderClass = HostClassCache.load(loader, XML_READER_CLASS, false);
                final Class<?> xmlParamClass = HostClassCache.load(loader, XML_PARAM_CLASS, false);
                final Class<?> archiveReaderClass = HostClassCache.load(loader, ARCHIVE_READER_CLASS, false);
                final Class<?> serializeManagerClass = HostClassCache.load(loader, SERIALIZE_MANAGER_CLASS, false);
                final Class<?> classSerializerClass = HostClassCache.load(loader, CLASS_SERIALIZER_CLASS, false);
                final Class<?> customClassSerializerClass = loadOptionalClass(CUSTOM_CLASS_SERIALIZER_CLASS, loader);
                final Class<?> propertySetClass = HostClassCache.load(loader, PROPERTY_SET_CLASS, false);
                final Class<?> simpleSerializerClass = HostClassCache.load(loader, SIMPLE_SERIALIZER_IFACE, false);
                final Class<?> postProcessClass = HostClassCache.load(loader, POST_PROCESS_IFACE, false);
                final Class<?> cArrayListClass = HostClassCache.load(loader, CARRAY_LIST_CLASS, false);

                final Class<?> jdomFactoryClass = HostClassCache.load(loader, JDOM_FACTORY_CLASS, false);
                final Class<?> jdomElementClass = HostClassCache.load(loader, JDOM_ELEMENT_CLASS, false);
                final Class<?> jdomAttrClass = HostClassCache.load(loader, JDOM_ATTRIBUTE_CLASS, false);
                final Class<?> jdomPiClass = HostClassCache.load(loader, JDOM_PI_CLASS, false);
                final Class<?> jdomParentClass = HostClassCache.load(loader, JDOM_PARENT_CLASS, false);
                final Class<?> jdomContentClass = HostClassCache.load(loader, JDOM_CONTENT_CLASS, false);

                final Class<?> function0Class = HostClassCache.load(loader, KOTLIN_FUNCTION0_CLASS, false);
                final Class<?> kMutableProp1Class = HostClassCache.load(loader, KOTLIN_MUTABLE_PROP1_CLASS, false);
                final Class<?> kCallableClass = HostClassCache.load(loader, KOTLIN_CALLABLE_CLASS, false);

                final MethodHandles.Lookup lookup = MethodHandles.lookup();

                final Constructor<?> readerCtor =
                        HostHandleBinder.publicConstructor(xmlReaderClass, archiveReaderClass, HashMap.class);
                final MethodHandle newXmlReader = lookup.unreflectConstructor(readerCtor)
                        .asType(MethodType.methodType(Object.class, Object.class, HashMap.class));

                final MethodHandle parsePi = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                xmlReaderClass,
                                hostSymbol("xmlReader.parseProcessingInstruction"),
                                jdomPiClass,
                                cArrayListClass),
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class));
                final MethodHandle parseImport = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                xmlReaderClass,
                                hostSymbol("xmlReader.parseImport"),
                                String.class,
                                String.class,
                                cArrayListClass),
                        MethodType.methodType(void.class, Object.class, String.class, String.class, Object.class));
                final MethodHandle findSerializer = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                xmlReaderClass, hostSymbol("xmlReader.findSerializerCore"), String.class),
                        MethodType.methodType(Object.class, Object.class, String.class));
                final MethodHandle getClassByTagName = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                xmlReaderClass, hostSymbol("xmlReader.getClassByTagName"), String.class),
                        MethodType.methodType(Class.class, Object.class, String.class));

                final Field refsField = HostHandleBinder.open(
                        HostHandleBinder.declaredField(xmlReaderClass, hostSymbol("xmlReader.readObjectRefs")));
                final MethodHandle getReadObjectRefs =
                        lookup.unreflectGetter(refsField).asType(MethodType.methodType(Map.class, Object.class));

                final Field postTasksField = HostHandleBinder.open(
                        HostHandleBinder.declaredField(xmlReaderClass, hostSymbol("xmlReader.postProcessTasks")));
                final MethodHandle getPostProcessTasks =
                        lookup.unreflectGetter(postTasksField).asType(MethodType.methodType(List.class, Object.class));

                final Object serializeManagerInstance = HostHandleBinder.publicField(
                                serializeManagerClass, hostSymbol("serializeManager.instance"))
                        .get(null);
                final MethodHandle findOrBuildObjSerializer = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                serializeManagerClass,
                                hostSymbol("serializeManager.findOrBuildObjectSerializer"),
                                Class.class,
                                xmlParamClass),
                        MethodType.methodType(Object.class, Object.class, Class.class, Object.class));

                final MethodHandle getPropertyMap = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                classSerializerClass, hostSymbol("classSerializer.getNameInParentToPropertySetMap")),
                        MethodType.methodType(Map.class, Object.class));
                final MethodHandle getProperty = unreflectMethod(
                        HostHandleBinder.publicMethod(propertySetClass, hostSymbol("propertySet.getProperty")),
                        MethodType.methodType(Object.class, Object.class));
                final MethodHandle getBackingField = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                propertySetClass, hostSymbol("propertySet.getBackingFieldMethod")),
                        MethodType.methodType(Field.class, Object.class));

                final MethodHandle serCreate = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                simpleSerializerClass,
                                hostSymbol("classSerializer.createInstance"),
                                jdomElementClass,
                                xmlReaderClass),
                        MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
                final MethodHandle serSetup = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                simpleSerializerClass,
                                hostSymbol("classSerializer.setupInstance"),
                                jdomElementClass,
                                Object.class,
                                xmlReaderClass),
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class, Object.class));
                final MethodHandle onDeserialized = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                postProcessClass,
                                hostSymbol("xmlPostProcess.onDeserialized"),
                                jdomElementClass,
                                xmlReaderClass),
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class));

                final MethodHandle newEmptyCArrayList = lookup.unreflectConstructor(
                                HostHandleBinder.publicConstructor(cArrayListClass))
                        .asType(MethodType.methodType(Object.class));
                final MethodHandle newSizedCArrayList = lookup.unreflectConstructor(
                                HostHandleBinder.publicConstructor(cArrayListClass, int.class))
                        .asType(MethodType.methodType(Object.class, int.class));

                final MethodHandle newUncheckedJdomFactory = lookup.unreflectConstructor(
                                HostHandleBinder.publicConstructor(jdomFactoryClass))
                        .asType(MethodType.methodType(Object.class));
                final MethodHandle jdomElement = unreflectMethod(
                        HostHandleBinder.publicMethod(jdomFactoryClass, "element", String.class),
                        MethodType.methodType(Object.class, Object.class, String.class));
                final MethodHandle jdomAttribute = unreflectMethod(
                        HostHandleBinder.publicMethod(jdomFactoryClass, "attribute", String.class, String.class),
                        MethodType.methodType(Object.class, Object.class, String.class, String.class));
                final MethodHandle jdomText = unreflectMethod(
                        HostHandleBinder.publicMethod(jdomFactoryClass, "text", String.class),
                        MethodType.methodType(Object.class, Object.class, String.class));
                final MethodHandle jdomCdata = unreflectMethod(
                        HostHandleBinder.publicMethod(jdomFactoryClass, "cdata", String.class),
                        MethodType.methodType(Object.class, Object.class, String.class));
                final MethodHandle jdomPi = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                jdomFactoryClass, "processingInstruction", String.class, String.class),
                        MethodType.methodType(Object.class, Object.class, String.class, String.class));
                final MethodHandle jdomAddContent = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                jdomFactoryClass, "addContent", jdomParentClass, jdomContentClass),
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class));
                final MethodHandle jdomSetAttribute = unreflectMethod(
                        HostHandleBinder.publicMethod(
                                jdomFactoryClass, "setAttribute", jdomElementClass, jdomAttrClass),
                        MethodType.methodType(void.class, Object.class, Object.class, Object.class));

                final MethodHandle function0Invoke = unreflectMethod(
                        HostHandleBinder.publicMethod(function0Class, "invoke"),
                        MethodType.methodType(void.class, Object.class));
                final MethodHandle kMutableGetSetter = unreflectMethod(
                        HostHandleBinder.publicMethod(kMutableProp1Class, "getSetter"),
                        MethodType.methodType(Object.class, Object.class));
                final MethodHandle kCallableCall = unreflectMethod(
                        HostHandleBinder.publicMethod(kCallableClass, "call", Object[].class),
                        MethodType.methodType(void.class, Object.class, Object[].class));
                MethodHandle kCallableSetAccessible = null;
                try {
                    final Class<?> callablesJvmClass = HostClassCache.load(loader, KOTLIN_CALLABLES_JVM_CLASS, false);
                    kCallableSetAccessible = unreflectMethod(
                            HostHandleBinder.publicMethod(
                                    callablesJvmClass, "setAccessible", kCallableClass, boolean.class),
                            MethodType.methodType(void.class, Object.class, boolean.class));
                } catch (final Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                    kCallableSetAccessible = null;
                }

                MethodHandle getVersion = null;
                try {
                    getVersion = unreflectMethod(
                            HostHandleBinder.publicMethod(xmlReaderClass, METHOD_GET_VERSION, String.class),
                            MethodType.methodType(Integer.class, Object.class, String.class));
                } catch (final Throwable ignored) {
                    FatalErrors.rethrowIfFatal(ignored);
                    getVersion = null;
                }

                final Class<?> guidType = loadOptionalClass(GUID_CLASS, loader);
                MethodHandle guidSetUuid = null;
                MethodHandle guidSetDebugString = null;
                if (guidType != null) {
                    try {
                        final Field uuidField =
                                HostHandleBinder.open(HostHandleBinder.declaredField(guidType, FIELD_GUID_UUID));
                        guidSetUuid = lookup.unreflectSetter(uuidField)
                                .asType(MethodType.methodType(void.class, Object.class, UUID.class));
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        guidSetUuid = null;
                    }
                    try {
                        guidSetDebugString = unreflectMethod(
                                HostHandleBinder.publicMethod(guidType, METHOD_SET_DEBUG_STRING, String.class),
                                MethodType.methodType(void.class, Object.class, String.class));
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        guidSetDebugString = null;
                    }
                }

                final Class<?> floatColorType = loadOptionalClass(FLOAT_COLOR_CLASS, loader);
                MethodHandle newFloatColor4 = null;
                if (floatColorType != null) {
                    try {
                        final Constructor<?> ctor = HostHandleBinder.publicConstructor(
                                floatColorType, float.class, float.class, float.class, float.class);
                        newFloatColor4 = lookup.unreflectConstructor(ctor)
                                .asType(MethodType.methodType(
                                        Object.class, float.class, float.class, float.class, float.class));
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        newFloatColor4 = null;
                    }
                }

                final Class<?> affineType = loadOptionalClass(AFFINE_CLASS, loader);
                MethodHandle newAffine = null;
                if (affineType != null) {
                    try {
                        final Constructor<?> ctor = HostHandleBinder.publicConstructor(affineType);
                        newAffine = lookup.unreflectConstructor(ctor).asType(MethodType.methodType(Object.class));
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        newAffine = null;
                    }
                }

                final Class<?> sizeType = loadOptionalClass(SIZE_CLASS, loader);
                MethodHandle newSize2 = null;
                if (sizeType != null) {
                    try {
                        final Constructor<?> ctor = HostHandleBinder.publicConstructor(sizeType, int.class, int.class);
                        newSize2 = lookup.unreflectConstructor(ctor)
                                .asType(MethodType.methodType(Object.class, int.class, int.class));
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        newSize2 = null;
                    }
                }

                final Class<?> idType = loadOptionalClass(ID_CLASS, loader);
                MethodHandle idSetIdString = null;
                if (idType != null) {
                    try {
                        idSetIdString = unreflectMethod(
                                HostHandleBinder.publicMethod(idType, METHOD_INTERNAL_SET_ID_STRING, String.class),
                                MethodType.methodType(void.class, Object.class, String.class));
                    } catch (final Throwable ignored) {
                        FatalErrors.rethrowIfFatal(ignored);
                        try {
                            idSetIdString = unreflectMethod(
                                    HostHandleBinder.declaredMethodMember(idType, METHOD_SET_ID_STRING, String.class),
                                    MethodType.methodType(void.class, Object.class, String.class));
                        } catch (final Throwable fallbackIgnored) {
                            FatalErrors.rethrowIfFatal(fallbackIgnored);
                            idSetIdString = null;
                        }
                    }
                }

                return new HostBinding(
                        classSerializerClass,
                        customClassSerializerClass,
                        postProcessClass,
                        kMutableProp1Class,
                        jdomElementClass,
                        xmlReaderClass,
                        guidType,
                        floatColorType,
                        affineType,
                        sizeType,
                        idType,
                        serializeManagerInstance,
                        newXmlReader,
                        parsePi,
                        parseImport,
                        findSerializer,
                        getClassByTagName,
                        getVersion,
                        getReadObjectRefs,
                        getPostProcessTasks,
                        findOrBuildObjSerializer,
                        getPropertyMap,
                        getProperty,
                        getBackingField,
                        serCreate,
                        serSetup,
                        onDeserialized,
                        newEmptyCArrayList,
                        newSizedCArrayList,
                        newUncheckedJdomFactory,
                        jdomElement,
                        jdomAttribute,
                        jdomText,
                        jdomCdata,
                        jdomPi,
                        jdomAddContent,
                        jdomSetAttribute,
                        function0Invoke,
                        kMutableGetSetter,
                        kCallableCall,
                        kCallableSetAccessible,
                        guidSetUuid,
                        guidSetDebugString,
                        newFloatColor4,
                        newAffine,
                        newSize2,
                        idSetIdString);
            } catch (final Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                return new HostBinding(failure);
            }
        }

        private static Class<?> loadOptionalClass(final String className, final ClassLoader loader) {
            try {
                return HostClassCache.load(loader, className, false);
            } catch (final Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                return null;
            }
        }

        private static MethodHandle unreflectMethod(final Method method, final MethodType targetType)
                throws IllegalAccessException {
            try {
                final MethodHandles.Lookup lookup =
                        MethodHandles.privateLookupIn(method.getDeclaringClass(), MethodHandles.lookup());
                return lookup.unreflect(method).asType(targetType);
            } catch (final IllegalAccessException | RuntimeException ignored) {
                final Method opened = HostHandleBinder.open(method);
                return MethodHandles.lookup().unreflect(opened).asType(targetType);
            }
        }
    }
}
