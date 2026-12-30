package dev.turboism.adapter.cubism.optimization.modelopen.xml;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostTableHandleBinder;
import java.awt.geom.AffineTransform;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cached host reflective bindings for streaming XML deserialization anchored per host
 * {@link ClassLoader}, extracted from
 * {@code dev.turboism.adapter.cubism.optimization.modelopen.StreamingXmlDeserializeBridge}.
 */
public class StreamingXmlHostBinding {

    private static final String TABLE_NAME = "streaming-xml";
    private static final String EXCLUDED_GUID_CLASS = "com.live2d.type.CParameterControllableGuid";
    private static final String EXCLUDED_ID_CLASS = "com.live2d.cubism.doc.model.id.CParameterControllableId";
    private static final String METHOD_DESERIALIZE = hostSymbol("cImageResource.deserialize");

    /** Classification of host custom-serialized types that have a fast-path reader. */
    public enum CustomFastKind {
        /** No fast-path custom deserializer applies. */
        NONE,
        /** Host {@code com.live2d.type.Guid} type. */
        GUID,
        /** Host {@code com.live2d.type.CFloatColor} type. */
        FLOAT_COLOR,
        /** Host {@code com.live2d.type.CAffine} type. */
        AFFINE,
        /** Host {@code com.live2d.type.CSize} type. */
        SIZE,
        /** Host model identifier type. */
        ID
    }

    /** Cached fast-path classification and optional constructor handle for a custom host type. */
    public static final class CustomFastDescriptor {
        /** Shared sentinel descriptor indicating no custom fast path applies. */
        public static final CustomFastDescriptor NONE = new CustomFastDescriptor(CustomFastKind.NONE, null);

        /** Fast-path kind for the target host class. */
        public final CustomFastKind kind;
        /** Optional {@code (UUID) -> Object} constructor handle for {@link CustomFastKind#GUID} types. */
        public final MethodHandle guidUuidCtor;

        /**
         * Creates a custom fast-path descriptor.
         *
         * @param kind fast-path classification
         * @param guidUuidCtor optional {@link UUID} constructor handle for GUID subclasses, or {@code null}
         */
        public CustomFastDescriptor(final CustomFastKind kind, final MethodHandle guidUuidCtor) {
            this.kind = kind;
            this.guidUuidCtor = guidUuidCtor;
        }
    }

    /** Whether all required host XML deserialization bindings resolved successfully. */
    public final boolean available;
    /** Resolution failure captured when {@link #available} is {@code false}, or {@code null}. */
    public final Throwable resolutionFailure;
    /** Host {@code ClassSerializer} class. */
    public final Class<?> classSerializerType;
    /** Optional host {@code CustomClassSerializer} class. */
    public final Class<?> customClassSerializerType;
    /** Host {@code IXmlSerializable_postProcess} interface. */
    public final Class<?> postProcessType;
    /** Host {@code kotlin.reflect.KMutableProperty1} class. */
    public final Class<?> kMutableProperty1Type;
    /** Host {@code org.jdom.Element} class. */
    public final Class<?> jdomElementType;
    /** Host {@code com.live2d.serialize.XmlReader} class. */
    public final Class<?> xmlReaderType;
    /** Optional host {@code com.live2d.type.Guid} class. */
    public final Class<?> guidType;
    /** Optional host {@code com.live2d.type.CFloatColor} class. */
    public final Class<?> floatColorType;
    /** Optional host {@code com.live2d.type.CAffine} class. */
    public final Class<?> affineType;
    /** Optional host {@code com.live2d.type.CSize} class. */
    public final Class<?> sizeType;
    /** Optional host model identifier class. */
    public final Class<?> idType;
    /** Singleton host {@code SerializeManager} instance. */
    public final Object serializeManagerInstance;

    /** Handle constructing a host {@code XmlReader}. */
    public final MethodHandle newXmlReader;
    /** Handle invoking {@code XmlReader.parseProcessingInstruction}. */
    public final MethodHandle parseProcessingInstruction;
    /** Handle invoking {@code XmlReader.parseImport}. */
    public final MethodHandle parseImport;
    /** Handle invoking {@code SerializeManager.findSerializer}. */
    public final MethodHandle findSerializer;
    /** Handle invoking {@code SerializeManager.getClassByTagName}. */
    public final MethodHandle getClassByTagName;
    /** Handle invoking {@code XmlReader.getVersion}. */
    public final MethodHandle getVersion;
    /** Handle reading {@code XmlReader.readObjectRefs}. */
    public final MethodHandle getReadObjectRefs;
    /** Handle reading {@code XmlReader.postProcessTasks}. */
    public final MethodHandle getPostProcessTasks;
    /** Handle invoking {@code SerializeManager.findOrBuildObjectSerializer}. */
    public final MethodHandle findOrBuildObjectSerializer;
    /** Handle reading {@code ClassSerializer.propertyMap}. */
    public final MethodHandle getPropertyMap;
    /** Handle reading {@code PropertySet.property}. */
    public final MethodHandle getProperty;
    /** Handle reading {@code PropertySet.backingField}. */
    public final MethodHandle getBackingField;
    /** Handle invoking {@code ClassSerializer.createInstance}. */
    public final MethodHandle serializerCreateInstance;
    /** Handle invoking {@code ClassSerializer.setupInstance}. */
    public final MethodHandle serializerSetupInstance;
    /** Handle invoking {@code IXmlSerializable_postProcess.onDeserialized}. */
    public final MethodHandle onDeserialized;
    /** Handle constructing an empty host {@code CArrayList}. */
    public final MethodHandle newEmptyCArrayList;
    /** Handle constructing a sized host {@code CArrayList}. */
    public final MethodHandle newSizedCArrayList;
    /** Handle constructing a host {@code UncheckedJDOMFactory}. */
    public final MethodHandle newUncheckedJdomFactory;
    /** Handle constructing a JDOM {@code Element}. */
    public final MethodHandle jdomElement;
    /** Handle constructing a JDOM {@code Attribute}. */
    public final MethodHandle jdomAttribute;
    /** Handle constructing a JDOM {@code Text}. */
    public final MethodHandle jdomText;
    /** Handle constructing a JDOM {@code CDATA}. */
    public final MethodHandle jdomCdata;
    /** Handle constructing a JDOM {@code ProcessingInstruction}. */
    public final MethodHandle jdomPi;
    /** Handle invoking {@code Element.addContent}. */
    public final MethodHandle jdomAddContent;
    /** Handle invoking {@code Element.setAttribute}. */
    public final MethodHandle jdomSetAttribute;
    /** Handle invoking {@code kotlin.jvm.functions.Function0.invoke}. */
    public final MethodHandle function0Invoke;
    /** Handle invoking {@code KMutableProperty1.getSetter}. */
    public final MethodHandle kMutableGetSetter;
    /** Handle invoking {@code KCallable.call}. */
    public final MethodHandle kCallableCall;
    /** Handle invoking {@code KCallablesJvm.setAccessible}. */
    public final MethodHandle kCallableSetAccessible;
    /** Optional handle setting {@code Guid.uuid}. */
    public final MethodHandle guidSetUuid;
    /** Optional handle invoking {@code Guid.setDebugString}. */
    public final MethodHandle guidSetDebugString;
    /** Optional handle constructing a 4-component {@code CFloatColor}. */
    public final MethodHandle newFloatColor4;
    /** Optional handle constructing a {@code CAffine}. */
    public final MethodHandle newAffine;
    /** Optional handle constructing a 2-component {@code CSize}. */
    public final MethodHandle newSize2;
    /** Optional handle setting an identifier string on a host ID instance. */
    public final MethodHandle idSetIdString;

    private final ConcurrentHashMap<Class<?>, CustomFastDescriptor> customFastDescriptors = new ConcurrentHashMap<>();

    /**
     * Creates an unavailable binding capturing the host resolution failure.
     *
     * @param resolutionFailure failure encountered while resolving host bindings
     */
    protected StreamingXmlHostBinding(final Throwable resolutionFailure) {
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

    private StreamingXmlHostBinding(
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

    /**
     * Returns the cached custom fast-path descriptor for {@code clazz}.
     *
     * @param clazz host model type to classify
     * @return cached descriptor, or {@link CustomFastDescriptor#NONE} when no fast path applies
     */
    public CustomFastDescriptor getCustomFastDescriptor(final Class<?> clazz) {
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
            final MethodHandles.Lookup lookup = MethodHandles.publicLookup();
            final MethodHandle mh = lookup.findVirtual(
                    clazz, METHOD_DESERIALIZE, MethodType.methodType(void.class, elemType, readerType));
            return lookup.revealDirect(mh).getDeclaringClass() == clazz;
        } catch (final NoSuchMethodException | IllegalAccessException ignored) {
            return false;
        }
    }

    private static MethodHandle resolveOptionalUuidCtor(final Class<?> clazz) {
        try {
            return MethodHandles.publicLookup()
                    .findConstructor(clazz, MethodType.methodType(void.class, UUID.class))
                    .asType(MethodType.methodType(Object.class, UUID.class));
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    /**
     * Resolves host XML deserialization bindings against the given host {@link ClassLoader}.
     *
     * @param loader host application class loader
     * @return resolved binding instance (check {@link #available} before use)
     */
    public static StreamingXmlHostBinding resolveBase(final ClassLoader loader) {
        try {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE_NAME, loader);
            final Class<?> xmlReaderClass = binder.loadClass("xmlReader");
            final Class<?> classSerializerClass = binder.loadClass("classSerializer");
            final Class<?> customClassSerializerClass = binder.optionalClass("customClassSerializer");
            final Class<?> postProcessClass = binder.loadClass("postProcess");
            final Class<?> jdomElementClass = binder.loadClass("jdomElement");
            final Class<?> kMutableProp1Class = binder.loadClass("kMutableProp1");

            final MethodHandle newXmlReader =
                    binder.construct("newXmlReader", MethodType.methodType(Object.class, Object.class, HashMap.class));
            final MethodHandle parsePi = binder.virtual(
                    "parseProcessingInstruction",
                    MethodType.methodType(void.class, Object.class, Object.class, Object.class));
            final MethodHandle parseImport = binder.virtual(
                    "parseImport",
                    MethodType.methodType(void.class, Object.class, String.class, String.class, Object.class));
            final MethodHandle findSerializer =
                    binder.virtual("findSerializer", MethodType.methodType(Object.class, Object.class, String.class));
            final MethodHandle getClassByTagName =
                    binder.virtual("getClassByTagName", MethodType.methodType(Class.class, Object.class, String.class));
            final MethodHandle getReadObjectRefs =
                    binder.getter("getReadObjectRefs", MethodType.methodType(Map.class, Object.class));
            final MethodHandle getPostProcessTasks =
                    binder.getter("getPostProcessTasks", MethodType.methodType(List.class, Object.class));

            final Object serializeManagerInstance = binder.getter(
                            "serializeManagerInstance", MethodType.methodType(Object.class))
                    .invokeExact();
            final MethodHandle findOrBuildObjSerializer = binder.virtual(
                    "findOrBuildObjectSerializer",
                    MethodType.methodType(Object.class, Object.class, Class.class, Object.class));

            final MethodHandle getPropertyMap =
                    binder.virtual("getPropertyMap", MethodType.methodType(Map.class, Object.class));
            final MethodHandle getProperty =
                    binder.virtual("getProperty", MethodType.methodType(Object.class, Object.class));
            final MethodHandle getBackingField =
                    binder.virtual("getBackingField", MethodType.methodType(Field.class, Object.class));

            final MethodHandle serCreate = binder.virtual(
                    "serializerCreateInstance",
                    MethodType.methodType(Object.class, Object.class, Object.class, Object.class));
            final MethodHandle serSetup = binder.virtual(
                    "serializerSetupInstance",
                    MethodType.methodType(void.class, Object.class, Object.class, Object.class, Object.class));
            final MethodHandle onDeserialized = binder.virtual(
                    "onDeserialized", MethodType.methodType(void.class, Object.class, Object.class, Object.class));

            final MethodHandle newEmptyCArrayList =
                    binder.construct("newEmptyCArrayList", MethodType.methodType(Object.class));
            final MethodHandle newSizedCArrayList =
                    binder.construct("newSizedCArrayList", MethodType.methodType(Object.class, int.class));

            final MethodHandle newUncheckedJdomFactory =
                    binder.construct("newUncheckedJdomFactory", MethodType.methodType(Object.class));
            final MethodHandle jdomElement =
                    binder.virtual("jdomElement", MethodType.methodType(Object.class, Object.class, String.class));
            final MethodHandle jdomAttribute = binder.virtual(
                    "jdomAttribute", MethodType.methodType(Object.class, Object.class, String.class, String.class));
            final MethodHandle jdomText =
                    binder.virtual("jdomText", MethodType.methodType(Object.class, Object.class, String.class));
            final MethodHandle jdomCdata =
                    binder.virtual("jdomCdata", MethodType.methodType(Object.class, Object.class, String.class));
            final MethodHandle jdomPi = binder.virtual(
                    "jdomPi", MethodType.methodType(Object.class, Object.class, String.class, String.class));
            final MethodHandle jdomAddContent = binder.virtual(
                    "jdomAddContent", MethodType.methodType(void.class, Object.class, Object.class, Object.class));
            final MethodHandle jdomSetAttribute = binder.virtual(
                    "jdomSetAttribute", MethodType.methodType(void.class, Object.class, Object.class, Object.class));

            final MethodHandle function0Invoke =
                    binder.virtual("function0Invoke", MethodType.methodType(void.class, Object.class));
            final MethodHandle kMutableGetSetter =
                    binder.virtual("kMutableGetSetter", MethodType.methodType(Object.class, Object.class));
            final MethodHandle kCallableCall =
                    binder.virtual("kCallableCall", MethodType.methodType(void.class, Object.class, Object[].class));
            final MethodHandle kCallableSetAccessible = optionalHandle(() -> binder.optionalStaticCall(
                    "kCallableSetAccessible", MethodType.methodType(void.class, Object.class, boolean.class)));
            final MethodHandle getVersion = optionalHandle(() -> binder.optionalVirtual(
                    "getVersion", MethodType.methodType(Integer.class, Object.class, String.class)));

            final Class<?> guidType = binder.optionalClass("guid");
            final MethodHandle guidSetUuid = guidType == null
                    ? null
                    : optionalHandle(() -> binder.optionalSetter(
                            "guidSetUuid", MethodType.methodType(void.class, Object.class, UUID.class)));
            final MethodHandle guidSetDebugString = guidType == null
                    ? null
                    : optionalHandle(() -> binder.optionalVirtual(
                            guidType,
                            "guidSetDebugString",
                            MethodType.methodType(void.class, Object.class, String.class)));

            final Class<?> floatColorType = binder.optionalClass("floatColor");
            final MethodHandle newFloatColor4 = floatColorType == null
                    ? null
                    : optionalHandle(() -> binder.optionalConstruct(
                            "newFloatColor4",
                            MethodType.methodType(Object.class, float.class, float.class, float.class, float.class)));

            final Class<?> affineType = binder.optionalClass("affine");
            final MethodHandle newAffine = affineType == null
                    ? null
                    : optionalHandle(() -> binder.optionalConstruct("newAffine", MethodType.methodType(Object.class)));

            final Class<?> sizeType = binder.optionalClass("size");
            final MethodHandle newSize2 = sizeType == null
                    ? null
                    : optionalHandle(() -> binder.optionalConstruct(
                            "newSize2", MethodType.methodType(Object.class, int.class, int.class)));

            final Class<?> idType = binder.optionalClass("id");
            MethodHandle idSetIdString = null;
            if (idType != null) {
                idSetIdString = optionalHandle(() -> binder.optionalVirtual(
                        idType,
                        "idInternalSetIdString",
                        MethodType.methodType(void.class, Object.class, String.class)));
                if (idSetIdString == null) {
                    idSetIdString = optionalHandle(() -> binder.optionalVirtual(
                            idType, "idSetIdString", MethodType.methodType(void.class, Object.class, String.class)));
                }
            }

            return new StreamingXmlHostBinding(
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
            return new StreamingXmlHostBinding(failure);
        }
    }

    @FunctionalInterface
    private interface OptionalHandleSupplier {
        MethodHandle get() throws Throwable;
    }

    private static MethodHandle optionalHandle(final OptionalHandleSupplier supplier) {
        try {
            return supplier.get();
        } catch (final Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
            return null;
        }
    }

    /**
     * Copy constructor for subclasses wrapping a resolved {@link StreamingXmlHostBinding}.
     *
     * @param other resolved base binding to copy fields from
     */
    protected StreamingXmlHostBinding(final StreamingXmlHostBinding other) {
        this.available = other.available;
        this.resolutionFailure = other.resolutionFailure;
        this.classSerializerType = other.classSerializerType;
        this.customClassSerializerType = other.customClassSerializerType;
        this.postProcessType = other.postProcessType;
        this.kMutableProperty1Type = other.kMutableProperty1Type;
        this.jdomElementType = other.jdomElementType;
        this.xmlReaderType = other.xmlReaderType;
        this.guidType = other.guidType;
        this.floatColorType = other.floatColorType;
        this.affineType = other.affineType;
        this.sizeType = other.sizeType;
        this.idType = other.idType;
        this.serializeManagerInstance = other.serializeManagerInstance;
        this.newXmlReader = other.newXmlReader;
        this.parseProcessingInstruction = other.parseProcessingInstruction;
        this.parseImport = other.parseImport;
        this.findSerializer = other.findSerializer;
        this.getClassByTagName = other.getClassByTagName;
        this.getVersion = other.getVersion;
        this.getReadObjectRefs = other.getReadObjectRefs;
        this.getPostProcessTasks = other.getPostProcessTasks;
        this.findOrBuildObjectSerializer = other.findOrBuildObjectSerializer;
        this.getPropertyMap = other.getPropertyMap;
        this.getProperty = other.getProperty;
        this.getBackingField = other.getBackingField;
        this.serializerCreateInstance = other.serializerCreateInstance;
        this.serializerSetupInstance = other.serializerSetupInstance;
        this.onDeserialized = other.onDeserialized;
        this.newEmptyCArrayList = other.newEmptyCArrayList;
        this.newSizedCArrayList = other.newSizedCArrayList;
        this.newUncheckedJdomFactory = other.newUncheckedJdomFactory;
        this.jdomElement = other.jdomElement;
        this.jdomAttribute = other.jdomAttribute;
        this.jdomText = other.jdomText;
        this.jdomCdata = other.jdomCdata;
        this.jdomPi = other.jdomPi;
        this.jdomAddContent = other.jdomAddContent;
        this.jdomSetAttribute = other.jdomSetAttribute;
        this.function0Invoke = other.function0Invoke;
        this.kMutableGetSetter = other.kMutableGetSetter;
        this.kCallableCall = other.kCallableCall;
        this.kCallableSetAccessible = other.kCallableSetAccessible;
        this.guidSetUuid = other.guidSetUuid;
        this.guidSetDebugString = other.guidSetDebugString;
        this.newFloatColor4 = other.newFloatColor4;
        this.newAffine = other.newAffine;
        this.newSize2 = other.newSize2;
        this.idSetIdString = other.idSetIdString;
    }
}
