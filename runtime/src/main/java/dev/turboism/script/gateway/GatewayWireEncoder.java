package dev.turboism.script.gateway;

import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.script.shm.SharedMemoryArena;
import dev.turboism.sdk.event.PluginCustomEvent;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
 * Package-private collaborator marshaling Java SDK return values and callback arguments onto the
 * MessagePack wire format for {@link GatewayWireCodec}.
 */
final class GatewayWireEncoder {

    private static final int SIGNED_LONG_BIT_LENGTH = 63;
    private static final long MAX_LONG_DECIMAL_DIGITS = 19L;
    private static final ReflectCaches.PerClassCache<Boolean> ENUM_SERIALIZE_AS_HANDLE =
            ReflectCaches.perClass(GatewayWireEncoder::computeSerializeEnumAsHandle);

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

    GatewayWireEncoder(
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
        if (javaValue instanceof Charset charset) {
            return charset.name();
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
            return session.components().transactionBatchExecutor.encodeBatchResultList(batchResultList);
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
        return registerHandle(javaValue);
    }

    private Map<String, Object> registerHandle(final Object javaValue) {
        final GatewayPermissionPolicy.ClassPermissionMetadata typeMeta =
                GatewayPermissionPolicy.metadataFor(javaValue.getClass());
        final String sdkType = typeMeta.primarySdkTypeName();
        final HandleCapabilityScope propagatedScope = typeMeta.canReceivePropagatedScope()
                ? session.components().invocationPermissions.currentCapabilityScope()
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
                session.components().sessionRegistrations.closeTrackedHandleDeterministically(trackedCloseable);
                session.components().sessionRegistrations.notifyReleaseCallbacks(associatedCallbacks);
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
                    session.components().sessionRegistrations.closeTrackedHandleDeterministically(trackedCloseable);
                    session.components().sessionRegistrations.notifyReleaseCallbacks(removed.callbackIds());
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

    static Number encodeBigInteger(final BigInteger value) {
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

    static Number encodeBigDecimal(final BigDecimal value) {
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
