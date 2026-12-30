package dev.turboism.adapter.cubism.optimization.modelopen.xml;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationModelHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostMemberReflector;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.geom.AffineTransform;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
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
    private static final String METHOD_GET_VERSION = hostSymbol("xmlReader.getVersion");
    private static final String METHOD_DESERIALIZE = hostSymbol("cImageResource.deserialize");
    private static final String METHOD_SET_DEBUG_STRING = hostSymbol("guid.setDebugString");
    private static final String FIELD_GUID_UUID = hostSymbol("guid.uuidField");
    private static final String METHOD_INTERNAL_SET_ID_STRING = hostSymbol("id.internalSetIdString");
    private static final String METHOD_SET_ID_STRING = hostSymbol("id.setIdString");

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
            return HostHandleBinder.declaredMethodMember(clazz, METHOD_DESERIALIZE, elemType, readerType) != null;
        } catch (final NoSuchMethodException ignored) {
            return false;
        }
    }

    private static MethodHandle resolveOptionalUuidCtor(final Class<?> clazz) {
        try {
            final Constructor<?> ctor = HostHandleBinder.publicConstructor(clazz, UUID.class);
            return HostMemberReflector.unreflectConstructor(ctor)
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

            final Constructor<?> readerCtor =
                    HostHandleBinder.publicConstructor(xmlReaderClass, archiveReaderClass, HashMap.class);
            final MethodHandle newXmlReader = HostMemberReflector.unreflectConstructor(readerCtor)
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
            final MethodHandle getReadObjectRefs = HostMemberReflector.unreflectGetter(refsField)
                    .asType(MethodType.methodType(Map.class, Object.class));

            final Field postTasksField = HostHandleBinder.open(
                    HostHandleBinder.declaredField(xmlReaderClass, hostSymbol("xmlReader.postProcessTasks")));
            final MethodHandle getPostProcessTasks = HostMemberReflector.unreflectGetter(postTasksField)
                    .asType(MethodType.methodType(List.class, Object.class));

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
                    HostHandleBinder.publicMethod(propertySetClass, hostSymbol("propertySet.getBackingFieldMethod")),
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

            final MethodHandle newEmptyCArrayList = HostMemberReflector.unreflectConstructor(
                            HostHandleBinder.publicConstructor(cArrayListClass))
                    .asType(MethodType.methodType(Object.class));
            final MethodHandle newSizedCArrayList = HostMemberReflector.unreflectConstructor(
                            HostHandleBinder.publicConstructor(cArrayListClass, int.class))
                    .asType(MethodType.methodType(Object.class, int.class));

            final MethodHandle newUncheckedJdomFactory = HostMemberReflector.unreflectConstructor(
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
                    HostHandleBinder.publicMethod(jdomFactoryClass, "addContent", jdomParentClass, jdomContentClass),
                    MethodType.methodType(void.class, Object.class, Object.class, Object.class));
            final MethodHandle jdomSetAttribute = unreflectMethod(
                    HostHandleBinder.publicMethod(jdomFactoryClass, "setAttribute", jdomElementClass, jdomAttrClass),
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
                    guidSetUuid = HostMemberReflector.unreflectSetter(uuidField)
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
                    newFloatColor4 = HostMemberReflector.unreflectConstructor(ctor)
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
                    newAffine =
                            HostMemberReflector.unreflectConstructor(ctor).asType(MethodType.methodType(Object.class));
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
                    newSize2 = HostMemberReflector.unreflectConstructor(ctor)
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
        return HostMemberReflector.unreflectMethod(method).asType(targetType);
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
