package dev.turboism.script.gateway;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.event.PluginCustomEvent;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.io.StringReader;
import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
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
import java.util.concurrent.CompletionStage;

/**
 * Package-private collaborator implementing three-tier wire payload marshaling
 * ({@code fromWire}, {@code toWire}, {@code compatibilityScore}) for
 * {@link PythonSdkGatewaySession}.
 */
final class GatewayWireCodec {

    private static final int SIGNED_LONG_BIT_LENGTH = 63;
    private static final long MAX_LONG_DECIMAL_DIGITS = 19L;
    private static final ReflectCaches.PerClassCache<Boolean> ENUM_SERIALIZE_AS_HANDLE =
            ReflectCaches.perClass(GatewayWireCodec::computeSerializeEnumAsHandle);

    private final PythonSdkGatewaySession session;
    private final String ownerId;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;
    private final SharedMemoryArena sharedMemory;
    private final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec;
    private final GatewayStreamAndFutureManager streamAndFutureManager;
    private final GatewayCallbackLifecycle callbackLifecycle;
    private final SessionRegistrationTracker trackedRegistrations;
    private final Set<String> reservedWireTags;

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
        this.streamAndFutureManager = Objects.requireNonNull(streamAndFutureManager, "streamAndFutureManager");
        this.callbackLifecycle = Objects.requireNonNull(callbackLifecycle, "callbackLifecycle");
        this.trackedRegistrations = Objects.requireNonNull(trackedRegistrations, "trackedRegistrations");
        this.reservedWireTags = Objects.requireNonNull(reservedWireTags, "reservedWireTags");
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
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return callbackLifecycle.createMultiMethodCallbackProxy(
                        targetType, GatewayCallbackLifecycle.parseCallbackMethodMap(rawMethodMap), syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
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
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
                return (T) callbackLifecycle.createMultiMethodCallbackProxy(
                        SdkTypeDescriptor.of(targetType),
                        GatewayCallbackLifecycle.parseCallbackMethodMap(rawMethodMap),
                        syncMarked);
            }
            if (map.get("$cb") instanceof Number cbId && targetType.isInterface()) {
                final boolean syncMarked = Boolean.TRUE.equals(map.get("sync"));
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

    Object toWire(final Object javaValue) throws Exception {
        if (javaValue == null
                || javaValue instanceof Boolean
                || javaValue instanceof Integer
                || javaValue instanceof Long
                || javaValue instanceof Short
                || javaValue instanceof Byte
                || javaValue instanceof Double
                || javaValue instanceof Float
                || javaValue instanceof String) {
            return javaValue;
        }
        if (javaValue instanceof BigInteger bigInt) {
            return encodeBigInteger(bigInt);
        }
        if (javaValue instanceof BigDecimal bigDec) {
            return encodeBigDecimal(bigDec);
        }
        if (javaValue instanceof Character ch) {
            return ch.toString();
        }
        if (javaValue instanceof Optional<?> opt) {
            return opt.isPresent() ? toWire(opt.orElseThrow()) : null;
        }
        if (javaValue instanceof OptionalInt optInt) {
            return optInt.isPresent() ? optInt.getAsInt() : null;
        }
        if (javaValue instanceof OptionalLong optLong) {
            return optLong.isPresent() ? optLong.getAsLong() : null;
        }
        if (javaValue instanceof OptionalDouble optDouble) {
            return optDouble.isPresent() ? optDouble.getAsDouble() : null;
        }
        if (javaValue instanceof Path path) {
            return pathAndCustomEventCodec.issueHostPathEnvelope(path);
        }
        if (javaValue instanceof java.net.URI uri) {
            return uri.toString();
        }
        if (javaValue instanceof Duration duration) {
            return duration.toNanos() / 1_000_000_000.0;
        }
        if (javaValue instanceof Instant instant) {
            return instant.getEpochSecond() + (instant.getNano() / 1_000_000_000.0);
        }
        if (javaValue instanceof Locale locale) {
            return locale.toLanguageTag();
        }
        if (javaValue instanceof Class<?> cls) {
            return Map.of("$cls", cls.getName());
        }
        if (javaValue instanceof Enum<?> e && !shouldSerializeEnumAsHandle(e)) {
            return Map.of("$e", e.getDeclaringClass().getName(), "v", e.name());
        }
        if (javaValue instanceof byte[] bytes) {
            if (sharedMemory != null && bytes.length >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeBytes(
                        bytes, "|u1", new SharedMemoryArena.ListShape(new int[] {bytes.length}));
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            return bytes;
        }
        if (javaValue instanceof double[] doubles) {
            if (sharedMemory != null
                    && doubles.length * Double.BYTES >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeDoubles(doubles);
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            final List<Double> out = new ArrayList<>(doubles.length);
            for (double v : doubles) {
                out.add(v);
            }
            return out;
        }
        if (javaValue instanceof float[] floats) {
            if (sharedMemory != null && floats.length * Float.BYTES >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeFloats(floats);
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            final List<Double> out = new ArrayList<>(floats.length);
            for (float v : floats) {
                out.add((double) v);
            }
            return out;
        }
        if (javaValue instanceof int[] ints) {
            if (sharedMemory != null && ints.length * Integer.BYTES >= SharedMemoryArena.INLINE_ARRAY_THRESHOLD_BYTES) {
                final SharedMemoryArena.Slice slice = sharedMemory.writeInts(ints);
                if (slice != null) {
                    return sliceToMap(slice);
                }
            }
            final List<Integer> out = new ArrayList<>(ints.length);
            for (int v : ints) {
                out.add(v);
            }
            return out;
        }
        if (javaValue.getClass().isArray()) {
            final int len = Array.getLength(javaValue);
            final List<Object> out = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                out.add(toWire(Array.get(javaValue, i)));
            }
            return out;
        }
        if (javaValue instanceof CompletionStage<?> stage) {
            return streamAndFutureManager.wrapCompletionStage(stage);
        }
        if (javaValue instanceof InputStream stream) {
            return streamAndFutureManager.registerStreamHandle(stream);
        }
        if (javaValue instanceof Throwable failure) {
            final Map<String, Object> out = new LinkedHashMap<>(6);
            out.put("$err", failure.getClass().getName());
            out.put("msg", failure.getMessage() != null ? failure.getMessage() : "");
            final Map<String, Object> fields = streamAndFutureManager.encodeExceptionFields(failure);
            if (!fields.isEmpty()) {
                out.put("fields", fields);
            }
            return out;
        }
        if (javaValue instanceof GatewayTransactionBatchExecutor.BatchResultList batchResultList) {
            return session.transactionBatchExecutor().encodeBatchResultList(batchResultList);
        }
        if (javaValue instanceof PluginCustomEvent customEvent) {
            return GatewayHostPathAndCustomEventCodec.encodeCustomEvent(customEvent, reservedWireTags);
        }
        if (javaValue instanceof Record) {
            final Object encodedRecord = dispatcher.tryEncodeRecord(javaValue, session);
            if (encodedRecord != null) {
                return encodedRecord;
            }
        }
        if (javaValue instanceof Map<?, ?> map) {
            boolean allPlainStringKeys = true;
            for (Object key : map.keySet()) {
                if (!(key instanceof String s) || reservedWireTags.contains(s)) {
                    allPlainStringKeys = false;
                    break;
                }
            }
            if (allPlainStringKeys) {
                final Map<String, Object> out = new LinkedHashMap<>();
                for (Map.Entry<?, ?> e : map.entrySet()) {
                    out.put((String) e.getKey(), toWire(e.getValue()));
                }
                return out;
            }
            final List<Object> entries = new ArrayList<>(map.size());
            for (Map.Entry<?, ?> e : map.entrySet()) {
                final List<Object> pair = new ArrayList<>(2);
                pair.add(toWire(e.getKey()));
                pair.add(toWire(e.getValue()));
                entries.add(pair);
            }
            return Map.of("$map", entries);
        }
        if (javaValue instanceof Iterable<?> iter) {
            final List<Object> out = new ArrayList<>();
            for (Object item : iter) {
                out.add(toWire(item));
            }
            return out;
        }
        final GatewayPermissionPolicy.ClassPermissionMetadata typeMeta =
                GatewayPermissionPolicy.metadataFor(javaValue.getClass());
        final String sdkType = typeMeta.primarySdkTypeName();
        final HandleCapabilityScope propagatedScope = typeMeta.canReceivePropagatedScope()
                ? session.invocationPermissions().currentCapabilityScope()
                : null;
        final AutoCloseable trackedCloseable =
                GatewaySessionRegistrations.isSessionOwnedCloseable(javaValue) ? (AutoCloseable) javaValue : null;
        final GatewayCallbackLifecycle.CallCallbackContext activeContext = callbackLifecycle.currentContext();
        final List<Integer> associatedCallbacks =
                trackedCloseable != null && activeContext != null && !activeContext.callScopedOneShot
                        ? activeContext.resolveCallbackIds()
                        : List.of();
        boolean tracked = false;
        if (trackedCloseable != null) {
            tracked = trackedRegistrations.track(trackedCloseable, associatedCallbacks);
            if (activeContext != null && !activeContext.callScopedOneShot) {
                activeContext.markTrackedByRegistration();
            }
            if (!tracked) {
                // Close immediately when the session has already drained to prevent orphaned handles.
                session.sessionRegistrations().closeTrackedHandleDeterministically(trackedCloseable);
                session.sessionRegistrations().notifyReleaseCallbacks(associatedCallbacks);
            }
        }
        final long handleId;
        try {
            handleId = handles.register(ownerId, javaValue, sdkType, propagatedScope);
        } catch (RuntimeException failure) {
            if (tracked) {
                final SessionRegistrationTracker.TrackedEntry removed =
                        trackedRegistrations.untrackEntry(trackedCloseable);
                if (removed != null) {
                    session.sessionRegistrations().closeTrackedHandleDeterministically(trackedCloseable);
                    session.sessionRegistrations().notifyReleaseCallbacks(removed.callbackIds());
                }
            }
            throw failure;
        }
        return Map.of("$h", handleId, "$t", sdkType);
    }

    List<Object> encodeArgs(final Object[] methodArgs) throws Exception {
        final List<Object> encodedArgs = new ArrayList<>(methodArgs == null ? 0 : methodArgs.length);
        if (methodArgs != null) {
            for (Object a : methodArgs) {
                encodedArgs.add(toWire(a));
            }
        }
        return encodedArgs;
    }

    private static Map<String, Object> sliceToMap(final SharedMemoryArena.Slice slice) {
        final List<Integer> shape = new ArrayList<>(slice.shape().length);
        for (int d : slice.shape()) {
            shape.add(d);
        }
        final Map<String, Object> out = new LinkedHashMap<>(8);
        out.put("$shm", slice.path());
        out.put("off", slice.offset());
        out.put("len", slice.length());
        out.put("dt", slice.dtype());
        out.put("sh", shape);
        return out;
    }

    int compatibilityScore(final Object wireValue, final Class<?> targetType) {
        if (wireValue == null) {
            if (targetType.isPrimitive()) {
                return -1;
            }
            if (targetType == Optional.class
                    || targetType == OptionalInt.class
                    || targetType == OptionalLong.class
                    || targetType == OptionalDouble.class) {
                return 5;
            }
            return 1;
        }
        if ((targetType == OptionalInt.class || targetType == OptionalLong.class)
                && (wireValue instanceof Integer || wireValue instanceof Long)) {
            return 8;
        }
        if (targetType == OptionalDouble.class && wireValue instanceof Number) {
            return 7;
        }
        if ((targetType == String.class) && wireValue instanceof String) {
            return 10;
        }
        if ((targetType == boolean.class || targetType == Boolean.class) && wireValue instanceof Boolean) {
            return 10;
        }
        if ((targetType == int.class
                        || targetType == Integer.class
                        || targetType == long.class
                        || targetType == Long.class)
                && (wireValue instanceof Integer || wireValue instanceof Long)) {
            return 10;
        }
        if ((targetType == double.class
                        || targetType == Double.class
                        || targetType == float.class
                        || targetType == Float.class)
                && wireValue instanceof Number) {
            return 9;
        }
        if (targetType == byte[].class && wireValue instanceof byte[]) {
            return 10;
        }
        if (targetType.isArray() && WireArrayCodec.isBinaryArrayWireMap(wireValue)) {
            return WireArrayCodec.compatibilityScore((Map<?, ?>) wireValue, targetType);
        }
        if (InputStream.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof byte[]) {
                return 8;
            }
            if (wireValue instanceof Map<?, ?> m && (m.containsKey("$shm") || m.get("$arr") instanceof byte[])) {
                return 8;
            }
        }
        if (Reader.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof String) {
                return 8;
            }
            if (wireValue instanceof byte[]) {
                return 7;
            }
        }
        if (OutputStream.class.isAssignableFrom(targetType)) {
            if (wireValue instanceof Map<?, ?> m) {
                if (m.get("$h") instanceof Number hid) {
                    try {
                        final Object obj = handles.resolve(ownerId, hid.longValue());
                        return targetType.isInstance(obj) ? 10 : -1;
                    } catch (RuntimeException invalid) {
                        return -1;
                    }
                }
                if (targetType == OutputStream.class
                        && m.get("$cbm") instanceof Map<?, ?> rawMethodMap
                        && rawMethodMap.get("write") instanceof Number) {
                    return 8;
                }
            }
            if (targetType.isInstance(wireValue)) {
                return 10;
            }
            return -1;
        }
        if (Throwable.class.isAssignableFrom(targetType)) {
            if (targetType.isInstance(wireValue)) {
                return 10;
            }
            if (wireValue instanceof Map<?, ?> m && m.containsKey("$err")) {
                return 9;
            }
        }
        if (wireValue instanceof Map<?, ?> map) {
            if (map.get("$h") instanceof Number hid) {
                try {
                    final Object obj = handles.resolve(ownerId, hid.longValue());
                    if (targetType.isInstance(obj)) {
                        return 10;
                    }
                    return targetType == Optional.class ? 3 : -1;
                } catch (RuntimeException invalid) {
                    return -1;
                }
            }
            if ((map.get("$cb") != null || map.get("$cbm") != null) && targetType.isInterface()) {
                return 8;
            }
            if (map.get("$cls") != null && targetType == Class.class) {
                return 10;
            }
            if (map.containsKey("$p")) {
                if (targetType == Path.class) {
                    return pathAndCustomEventCodec.tryResolveHostPath(map) != null ? 10 : -1;
                }
                if (targetType == String.class) {
                    return pathAndCustomEventCodec.tryResolveHostPath(map) != null ? 9 : -1;
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (map.get("$e") instanceof String etype) {
                if (targetType.getName().equals(etype)) {
                    return 10;
                }
                if (targetType == Enum.class) {
                    return 8;
                }
                try {
                    final Class<?> resolved = dispatcher.resolveSdkClass(etype);
                    if (targetType.isAssignableFrom(resolved)) {
                        return 9;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Not an admitted SDK class
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (map.get("$r") instanceof String rtype) {
                if (targetType.getName().equals(rtype)) {
                    return 10;
                }
                try {
                    final Class<?> resolved = dispatcher.resolveSdkClass(rtype);
                    if (targetType.isAssignableFrom(resolved)) {
                        return 9;
                    }
                } catch (IllegalArgumentException ignored) {
                    // Not an admitted SDK class
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (map.get("$map") instanceof List<?>) {
                if (Map.class.isAssignableFrom(targetType)) {
                    return 10;
                }
                return targetType == Optional.class ? 3 : (targetType == Object.class ? 1 : -1);
            }
            if (!GatewayHostPathAndCustomEventCodec.isWireTagMap(map, reservedWireTags)
                    && Map.class.isAssignableFrom(targetType)) {
                return 8;
            }
        }
        if (wireValue instanceof List<?> && (Collection.class.isAssignableFrom(targetType) || targetType.isArray())) {
            return 7;
        }
        if (targetType == Optional.class) {
            return 3;
        }
        if (targetType == Object.class) {
            return 1;
        }
        return -1;
    }

    static boolean isUnavailableSentinel(final Object service) {
        if (!(service instanceof Enum<?> e)) {
            return false;
        }
        final Class<?> declaringClass = e.getDeclaringClass();
        final String simpleName = declaringClass.getSimpleName();
        if ("Unavailable".equals(simpleName)) {
            return true;
        }
        return simpleName.startsWith("Unavailable")
                && !GatewayPermissionPolicy.collectPublicSdkTypes(declaringClass)
                        .isEmpty();
    }

    static boolean shouldSerializeEnumAsHandle(final Enum<?> e) {
        if (e == null) {
            return false;
        }
        return isUnavailableSentinel(e) || ENUM_SERIALIZE_AS_HANDLE.get(e.getDeclaringClass());
    }

    private static boolean computeSerializeEnumAsHandle(final Class<?> declaringClass) {
        if (GatewayPermissionPolicy.collectPublicSdkTypes(declaringClass).isEmpty()) {
            return false;
        }
        return !Modifier.isPublic(declaringClass.getModifiers())
                || !declaringClass.getName().startsWith("dev.turboism.sdk.");
    }

    private static Number encodeBigInteger(final BigInteger value) {
        if (value.bitLength() <= SIGNED_LONG_BIT_LENGTH) {
            return value.longValueExact();
        }
        final double asDouble = value.doubleValue();
        if (!Double.isFinite(asDouble)) {
            throw new IllegalArgumentException(
                    "BigInteger value exceeds finite IEEE-754 double range and cannot be encoded on the wire");
        }
        return asDouble;
    }

    private static Number encodeBigDecimal(final BigDecimal value) {
        if (value.signum() == 0) {
            if (value.scale() <= 0) {
                return 0L;
            }
            return 0.0d;
        }
        if (value.scale() <= 0 && (long) value.precision() - (long) value.scale() <= MAX_LONG_DECIMAL_DIGITS) {
            final BigInteger exactInt = value.toBigIntegerExact();
            if (exactInt.bitLength() <= SIGNED_LONG_BIT_LENGTH) {
                return exactInt.longValueExact();
            }
        }
        final double asDouble = value.doubleValue();
        if (!Double.isFinite(asDouble)) {
            throw new IllegalArgumentException(
                    "BigDecimal value exceeds finite IEEE-754 double range and cannot be encoded on the wire");
        }
        return asDouble;
    }
}
