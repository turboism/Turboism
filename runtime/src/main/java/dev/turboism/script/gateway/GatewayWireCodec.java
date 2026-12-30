package dev.turboism.script.gateway;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.event.PluginCustomEvent;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.Array;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Package-private collaborator implementing three-tier wire payload marshaling
 * ({@code fromWire}, {@code toWire}, {@code compatibilityScore}) for
 * {@link PythonSdkGatewaySession}.
 */
final class GatewayWireCodec {

    private final PythonSdkGatewaySession session;
    private final String ownerId;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;
    private final SharedMemoryArena sharedMemory;
    private final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec;
    private final GatewayCallbackLifecycle callbackLifecycle;
    private final Set<String> reservedWireTags;
    private final GatewayWireEncoder encoder;
    private final GatewayWireCompatibilityScorer compatibilityScorer;

    GatewayWireCodec(
            final PythonSdkGatewaySession session,
            final String ownerId,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final SharedMemoryArena sharedMemory,
            final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec,
            final GatewayStreamAndFutureManager streamAndFutureManager,
            final GatewayCallbackLifecycle callbackLifecycle,
            final SessionRegistrationTracker trackedRegistrations,
            final Set<String> reservedWireTags) {
        this.session = Objects.requireNonNull(session, "session");
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.sharedMemory = sharedMemory;
        this.pathAndCustomEventCodec = Objects.requireNonNull(pathAndCustomEventCodec, "pathAndCustomEventCodec");
        this.callbackLifecycle = Objects.requireNonNull(callbackLifecycle, "callbackLifecycle");
        this.reservedWireTags = Objects.requireNonNull(reservedWireTags, "reservedWireTags");
        this.encoder = new GatewayWireEncoder(
                session,
                ownerId,
                handles,
                dispatcher,
                sharedMemory,
                pathAndCustomEventCodec,
                streamAndFutureManager,
                callbackLifecycle,
                trackedRegistrations,
                reservedWireTags);
        this.compatibilityScorer = new GatewayWireCompatibilityScorer(
                ownerId, handles, dispatcher, pathAndCustomEventCodec, reservedWireTags);
    }

    // Wire deserialization constructs generic collections/enums dynamically from SdkTypeDescriptor.
    @SuppressWarnings({"unchecked", "rawtypes"})
    Object fromWire(final Object wireValue, final SdkTypeDescriptor targetType) throws Exception {
        Objects.requireNonNull(targetType, "targetType");
        final Class<?> rawType = targetType.rawType();
        if (!targetType.isParameterized()) {
            return fromWire(wireValue, rawType);
        }
        if (wireValue == null) {
            if (rawType == Optional.class) {
                return Optional.empty();
            }
            return null;
        }
        if (rawType == Optional.class) {
            if (targetType.typeArgumentCount() != 1) {
                throw new IllegalArgumentException(
                        "Optional type descriptor requires 1 type argument, got " + targetType.typeArgumentCount());
            }
            return Optional.ofNullable(fromWire(wireValue, targetType.typeArgument(0)));
        }
        if (Map.class.isAssignableFrom(rawType)) {
            if (targetType.typeArgumentCount() != 2) {
                throw new IllegalArgumentException(
                        "Map type descriptor requires 2 type arguments, got " + targetType.typeArgumentCount());
            }
            if (wireValue instanceof Map<?, ?> map) {
                if (map.get("$h") instanceof Number hid) {
                    return rawType.cast(handles.resolve(ownerId, hid.longValue()));
                }
                final SdkTypeDescriptor keyType = targetType.typeArgument(0);
                final SdkTypeDescriptor valueType = targetType.typeArgument(1);
                if (map.get("$map") instanceof List<?> entries) {
                    return decodeTypedMap(entries, keyType, valueType);
                }
                final Map<Object, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put(fromWire(e.getKey(), keyType), fromWire(e.getValue(), valueType));
                }
                return unmodifiableMapSafe(out);
            }
            if (rawType.isInstance(wireValue)) {
                return rawType.cast(wireValue);
            }
            throw new IllegalArgumentException(
                    "Cannot coerce wire value " + wireValue.getClass().getName() + " to " + targetType);
        }
        if (Set.class.isAssignableFrom(rawType)
                || Collection.class.isAssignableFrom(rawType)
                || Iterable.class.isAssignableFrom(rawType)) {
            if (targetType.typeArgumentCount() != 1) {
                throw new IllegalArgumentException(
                        "Collection type descriptor requires 1 type argument, got " + targetType.typeArgumentCount());
            }
            if (wireValue instanceof Map<?, ?> map && map.get("$h") instanceof Number hid) {
                return rawType.cast(handles.resolve(ownerId, hid.longValue()));
            }
            if (wireValue instanceof Collection<?> coll) {
                final SdkTypeDescriptor elementType = targetType.typeArgument(0);
                final List<Object> decoded = new ArrayList<>(coll.size());
                for (Object item : coll) {
                    decoded.add(fromWire(item, elementType));
                }
                if (Set.class.isAssignableFrom(rawType)) {
                    return Set.copyOf(decoded);
                }
                return List.copyOf(decoded);
            }
            if (rawType.isInstance(wireValue)) {
                return rawType.cast(wireValue);
            }
            throw new IllegalArgumentException(
                    "Cannot coerce wire value " + wireValue.getClass().getName() + " to " + targetType);
        }
        if (wireValue instanceof Map<?, ?> map && rawType.isInterface()) {
            if (map.get("$cbm") instanceof Map<?, ?> rawMethodMap) {
                final boolean syncMarked = isCallbackSyncMarked(map, rawType);
                return callbackLifecycle.createMultiMethodCallbackProxy(
                        targetType, GatewayCallbackLifecycle.parseCallbackMethodMap(rawMethodMap), syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId) {
                final boolean syncMarked = isCallbackSyncMarked(map, rawType);
                return callbackLifecycle.createCallbackProxy(targetType, cbId.intValue(), syncMarked);
            }
        }
        return fromWire(wireValue, rawType);
    }

    // Wire deserialization branches verify targetType before casting each constructed value to T.
    @SuppressWarnings({"unchecked", "rawtypes"})
    <T> T fromWire(final Object wireValue, final Class<T> targetType) throws Exception {
        if (wireValue == null) {
            if (targetType == Optional.class) {
                return (T) Optional.empty();
            }
            if (targetType == OptionalInt.class) {
                return (T) OptionalInt.empty();
            }
            if (targetType == OptionalLong.class) {
                return (T) OptionalLong.empty();
            }
            if (targetType == OptionalDouble.class) {
                return (T) OptionalDouble.empty();
            }
            if (targetType.isPrimitive()) {
                throw new IllegalArgumentException(
                        "Null wire value cannot convert to primitive " + targetType.getName());
            }
            return null;
        }
        if (targetType == Object.class) {
            return (T) decodeDynamicWire(wireValue);
        }
        if (targetType == Optional.class) {
            return (T) Optional.ofNullable(decodeDynamicWire(wireValue));
        }
        if (targetType == OptionalInt.class) {
            return (T) OptionalInt.of(((Number) wireValue).intValue());
        }
        if (targetType == OptionalLong.class) {
            if (wireValue instanceof Number n) {
                return (T) OptionalLong.of(n.longValue());
            }
            throw new IllegalArgumentException("Expected number for OptionalLong, got "
                    + wireValue.getClass().getSimpleName());
        }
        if (targetType == OptionalDouble.class) {
            return (T) OptionalDouble.of(((Number) wireValue).doubleValue());
        }
        if (targetType == String.class) {
            if (wireValue instanceof Map<?, ?> map && map.containsKey("$p")) {
                return (T) pathAndCustomEventCodec.resolveHostPath(wireValue).toString();
            }
            return (T) String.valueOf(wireValue);
        }
        if (targetType == Boolean.class || targetType == boolean.class) {
            if (wireValue instanceof Boolean b) {
                return (T) b;
            }
            throw new IllegalArgumentException(
                    "Expected boolean, got " + wireValue.getClass().getSimpleName());
        }
        if (targetType == Integer.class || targetType == int.class) {
            return (T) Integer.valueOf(((Number) wireValue).intValue());
        }
        if (targetType == Long.class || targetType == long.class) {
            return (T) Long.valueOf(((Number) wireValue).longValue());
        }
        if (targetType == Short.class || targetType == short.class) {
            return (T) Short.valueOf(((Number) wireValue).shortValue());
        }
        if (targetType == Byte.class || targetType == byte.class) {
            return (T) Byte.valueOf(((Number) wireValue).byteValue());
        }
        if (targetType == Float.class || targetType == float.class) {
            return (T) Float.valueOf(((Number) wireValue).floatValue());
        }
        if (targetType == Double.class || targetType == double.class) {
            return (T) Double.valueOf(((Number) wireValue).doubleValue());
        }
        if (targetType == Character.class || targetType == char.class) {
            final String s = String.valueOf(wireValue);
            if (s.isEmpty()) {
                throw new IllegalArgumentException("Empty string cannot convert to char");
            }
            return (T) Character.valueOf(s.charAt(0));
        }
        if (targetType == Path.class) {
            return (T) pathAndCustomEventCodec.resolveHostPath(wireValue);
        }
        if (targetType == java.net.URI.class) {
            return (T) java.net.URI.create(String.valueOf(wireValue));
        }
        if (targetType == Duration.class) {
            final double seconds = ((Number) wireValue).doubleValue();
            return (T) Duration.ofNanos(Math.round(seconds * 1_000_000_000.0));
        }
        if (targetType == Instant.class) {
            final double epochSeconds = ((Number) wireValue).doubleValue();
            final long secs = (long) Math.floor(epochSeconds);
            final long nanos = Math.round((epochSeconds - secs) * 1_000_000_000.0);
            return (T) Instant.ofEpochSecond(secs, nanos);
        }
        if (targetType == Locale.class) {
            return (T) Locale.forLanguageTag(String.valueOf(wireValue));
        }
        if (targetType == Charset.class) {
            if (wireValue instanceof Charset charset) {
                return (T) charset;
            }
            if (wireValue instanceof String charsetName) {
                return (T) Charset.forName(charsetName);
            }
            throw new IllegalArgumentException(
                    "Expected charset name string, got " + wireValue.getClass().getSimpleName());
        }
        if (targetType == PluginCustomEvent.class) {
            return (T) GatewayHostPathAndCustomEventCodec.decodeCustomEvent(wireValue, reservedWireTags);
        }
        if (targetType == Class.class) {
            if (wireValue instanceof Map<?, ?> map && map.get("$cls") instanceof String cname) {
                return (T) dispatcher.resolveSdkClass(cname);
            }
            if (wireValue instanceof String cname) {
                return (T) dispatcher.resolveSdkClass(cname);
            }
        }
        if (targetType == Enum.class) {
            if (wireValue instanceof Map<?, ?> map
                    && map.get("$e") instanceof String etype
                    && map.get("v") instanceof String ename) {
                return (T) dispatcher.decodeValueType(etype, ename, session);
            }
        }
        if (targetType.isEnum()) {
            if (wireValue instanceof Map<?, ?> map && map.get("v") instanceof String ename) {
                return (T) Enum.valueOf((Class<? extends Enum>) targetType.asSubclass(Enum.class), ename);
            }
            if (wireValue instanceof String ename) {
                return (T) Enum.valueOf((Class<? extends Enum>) targetType.asSubclass(Enum.class), ename);
            }
        }
        if (Throwable.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof Map<?, ?> map) {
                if (map.get("$h") instanceof Number hid) {
                    final Object resolved = handles.resolve(ownerId, hid.longValue());
                    return targetType.cast(resolved);
                }
                if (map.containsKey("$err")) {
                    return decodeThrowable(map, targetType);
                }
            }
            if (targetType.isInstance(wireValue)) {
                return targetType.cast(wireValue);
            }
        }
        if (targetType == InputStream.class) {
            if (wireValue instanceof byte[] bytes) {
                return (T) new ByteArrayInputStream(bytes);
            }
            if (wireValue instanceof Map<?, ?> m) {
                if (m.get("$stream") instanceof Number sid) {
                    return targetType.cast(handles.resolve(ownerId, sid.longValue()));
                }
                if (m.get("$h") instanceof Number hid) {
                    return targetType.cast(handles.resolve(ownerId, hid.longValue()));
                }
                if (m.get("$shm") != null && sharedMemory != null) {
                    final byte[] bytes = sharedMemory.readBytes(
                            ((Number) m.get("off")).intValue(), ((Number) m.get("len")).intValue());
                    return (T) new ByteArrayInputStream(bytes);
                }
                if (m.get("$arr") instanceof byte[] bytes) {
                    return (T) new ByteArrayInputStream(bytes);
                }
            }
        }
        if (targetType == Reader.class) {
            if (wireValue instanceof String s) {
                return (T) new StringReader(s);
            }
            if (wireValue instanceof byte[] bytes) {
                return (T) new StringReader(new String(bytes, StandardCharsets.UTF_8));
            }
            if (wireValue instanceof Map<?, ?> m && m.get("$h") instanceof Number hid) {
                return targetType.cast(handles.resolve(ownerId, hid.longValue()));
            }
        }
        if (targetType == OutputStream.class) {
            if (wireValue instanceof OutputStream existing) {
                return (T) existing;
            }
            if (wireValue instanceof Map<?, ?> m) {
                if (m.get("$h") instanceof Number hid) {
                    return targetType.cast(handles.resolve(ownerId, hid.longValue()));
                }
                if (m.get("$cbm") instanceof Map<?, ?> rawMethodMap) {
                    return (T) callbackLifecycle.createCallbackOutputStream(
                            GatewayCallbackLifecycle.parseCallbackMethodMap(rawMethodMap));
                }
            }
        }
        if (targetType.isArray()) {
            return (T) decodeArray(wireValue, targetType);
        }
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                final Object resolved = handles.resolve(ownerId, hid.longValue());
                return targetType.cast(resolved);
            }
            if (map.get("$r") instanceof String rtype) {
                final Object rec = dispatcher.decodeValueType(rtype, map.get("f"), session);
                return targetType.cast(rec);
            }
            if (map.get("$e") instanceof String etype && map.get("v") instanceof String ename) {
                final Object enumVal = dispatcher.decodeValueType(etype, ename, session);
                return targetType.cast(enumVal);
            }
            if (map.get("$cbm") instanceof Map<?, ?> rawMethodMap && targetType.isInterface()) {
                final boolean syncMarked = isCallbackSyncMarked(map, targetType);
                return (T) callbackLifecycle.createMultiMethodCallbackProxy(
                        SdkTypeDescriptor.of(targetType),
                        GatewayCallbackLifecycle.parseCallbackMethodMap(rawMethodMap),
                        syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId && targetType.isInterface()) {
                final boolean syncMarked = isCallbackSyncMarked(map, targetType);
                return (T) callbackLifecycle.createCallbackProxy(
                        SdkTypeDescriptor.of(targetType), cbId.intValue(), syncMarked);
            }
            if (targetType.isRecord()) {
                return targetType.cast(dispatcher.decodeValueType(targetType.getName(), map, session));
            }
            if (Map.class.isAssignableFrom(targetType)) {
                if (map.get("$map") instanceof List<?> entries) {
                    return (T) decodeTypedMap(entries);
                }
                final Map<Object, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put(decodeDynamicWire(e.getKey()), decodeDynamicWire(e.getValue()));
                }
                return (T) unmodifiableMapSafe(out);
            }
        }
        if (wireValue instanceof List<?> list) {
            final List<Object> decoded = new ArrayList<>(list.size());
            for (Object item : list) {
                decoded.add(decodeDynamicWire(item));
            }
            if (Set.class.isAssignableFrom(targetType)) {
                return (T) Set.copyOf(decoded);
            }
            if (Collection.class.isAssignableFrom(targetType) || Iterable.class.isAssignableFrom(targetType)) {
                return (T) List.copyOf(decoded);
            }
        }
        if (targetType.isInstance(wireValue)) {
            return targetType.cast(wireValue);
        }
        throw new IllegalArgumentException(
                "Cannot coerce wire value " + wireValue.getClass().getName() + " to " + targetType.getName());
    }

    Object decodeDynamicWire(final Object wireValue) throws Exception {
        if (wireValue == null
                || wireValue instanceof Boolean
                || wireValue instanceof Number
                || wireValue instanceof String
                || wireValue instanceof byte[]) {
            return wireValue;
        }
        if (wireValue instanceof List<?> list) {
            final List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(decodeDynamicWire(item));
            }
            return List.copyOf(out);
        }
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$map") instanceof List<?> entries) {
                return decodeTypedMap(entries);
            }
            if (map.containsKey("$err")) {
                return decodeThrowable(map, Throwable.class);
            }
            if (map.get("$h") instanceof Number hid) {
                return handles.resolve(ownerId, hid.longValue());
            }
            if (map.get("$e") instanceof String etype && map.get("v") instanceof String ename) {
                return dispatcher.decodeValueType(etype, ename, session);
            }
            if (map.get("$r") instanceof String rtype) {
                if (PluginCustomEvent.class.getName().equals(rtype)) {
                    return GatewayHostPathAndCustomEventCodec.decodeCustomEvent(map, reservedWireTags);
                }
                return dispatcher.decodeValueType(rtype, map.get("f"), session);
            }
            if (map.get("$cls") instanceof String cname) {
                return dispatcher.resolveSdkClass(cname);
            }
            if (map.containsKey("$p")) {
                return pathAndCustomEventCodec.resolveHostPath(map);
            }
            final Map<Object, Object> out = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : map.entrySet()) {
                out.put(decodeDynamicWire(e.getKey()), decodeDynamicWire(e.getValue()));
            }
            return unmodifiableMapSafe(out);
        }
        return wireValue;
    }

    private Map<Object, Object> decodeTypedMap(final List<?> entries) throws Exception {
        final Map<Object, Object> out = new LinkedHashMap<>(entries.size() * 2);
        for (Object rawPair : entries) {
            if (!(rawPair instanceof List<?> pair) || pair.size() != 2) {
                throw new IllegalArgumentException("Malformed $map entry pair");
            }
            out.put(decodeDynamicWire(pair.get(0)), decodeDynamicWire(pair.get(1)));
        }
        return unmodifiableMapSafe(out);
    }

    private Map<Object, Object> decodeTypedMap(
            final List<?> entries, final SdkTypeDescriptor keyType, final SdkTypeDescriptor valueType)
            throws Exception {
        final Map<Object, Object> out = new LinkedHashMap<>(entries.size() * 2);
        for (Object rawPair : entries) {
            if (!(rawPair instanceof List<?> pair) || pair.size() != 2) {
                throw new IllegalArgumentException("Malformed $map entry pair");
            }
            out.put(fromWire(pair.get(0), keyType), fromWire(pair.get(1), valueType));
        }
        return unmodifiableMapSafe(out);
    }

    private static Map<Object, Object> unmodifiableMapSafe(final Map<Object, Object> map) {
        return Collections.unmodifiableMap(map);
    }

    private static <T> T decodeThrowable(final Map<?, ?> map, final Class<T> targetType) throws Exception {
        final String errType = map.get("$err") instanceof String s ? s : "";
        final String rawMsg = map.get("msg") != null ? String.valueOf(map.get("msg")) : "";
        final String message = !rawMsg.isEmpty() ? rawMsg : errType;
        if (targetType == Throwable.class || targetType == Exception.class || targetType == RuntimeException.class) {
            return targetType.cast(new RuntimeException(message));
        }
        try {
            return targetType.cast(HostHandleBinder.newInstance(
                    HostHandleBinder.publicConstructor(targetType, String.class), message));
        } catch (NoSuchMethodException noStringCtor) {
            throw new IllegalArgumentException(
                    "Cannot construct Throwable subtype " + targetType.getName(), noStringCtor);
        }
    }

    private Object decodeArray(final Object wireValue, final Class<?> arrayType) throws Exception {
        final Class<?> componentType = arrayType.getComponentType();
        if (componentType == byte.class && wireValue instanceof byte[] b) {
            return b;
        }
        if (WireArrayCodec.isBinaryArrayWireMap(wireValue)) {
            return WireArrayCodec.decode((Map<?, ?>) wireValue, arrayType, sharedMemory);
        }
        if (componentType == double.class && wireValue instanceof List<?> list) {
            final double[] out = new double[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = ((Number) list.get(i)).doubleValue();
            }
            return out;
        }
        if (componentType == float.class && wireValue instanceof List<?> list) {
            final float[] out = new float[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = ((Number) list.get(i)).floatValue();
            }
            return out;
        }
        if (componentType == int.class && wireValue instanceof List<?> list) {
            final int[] out = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                out[i] = ((Number) list.get(i)).intValue();
            }
            return out;
        }
        if (wireValue instanceof List<?> list) {
            final Object arr = Array.newInstance(componentType, list.size());
            for (int i = 0; i < list.size(); i++) {
                Array.set(arr, i, fromWire(list.get(i), componentType));
            }
            return arr;
        }
        throw new IllegalArgumentException("Cannot decode array of " + componentType.getName());
    }

    private boolean isCallbackSyncMarked(final Map<?, ?> map, final Class<?> interfaceType) {
        return Boolean.TRUE.equals(map.get("sync")) || callbackLifecycle.requiresSynchronousVoidCallback(interfaceType);
    }

    Object toWire(final Object javaValue) throws Exception {
        return encoder.toWire(javaValue);
    }

    List<Object> encodeArgs(final Object[] methodArgs) throws Exception {
        return encoder.encodeArgs(methodArgs);
    }

    int compatibilityScore(final Object wireValue, final Class<?> targetType) {
        return compatibilityScorer.compatibilityScore(wireValue, targetType);
    }

    static boolean isUnavailableSentinel(final Object service) {
        return GatewayWireEncoder.isUnavailableSentinel(service);
    }

    static boolean shouldSerializeEnumAsHandle(final Enum<?> e) {
        return GatewayWireEncoder.shouldSerializeEnumAsHandle(e);
    }
}
