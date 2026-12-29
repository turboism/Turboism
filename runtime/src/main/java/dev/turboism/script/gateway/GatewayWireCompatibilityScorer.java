package dev.turboism.script.gateway;

import java.io.InputStream;
import java.io.OutputStream;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Package-private collaborator scoring wire payload compatibility against Java
 * target types for overload resolution in {@link GatewayWireCodec}.
 */
final class GatewayWireCompatibilityScorer {

    private final String ownerId;
    private final ObjectHandleRegistry handles;
    private final SdkDispatchTable dispatcher;
    private final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec;
    private final Set<String> reservedWireTags;

    GatewayWireCompatibilityScorer(
            final String ownerId,
            final ObjectHandleRegistry handles,
            final SdkDispatchTable dispatcher,
            final GatewayHostPathAndCustomEventCodec pathAndCustomEventCodec,
            final Set<String> reservedWireTags) {
        this.ownerId = Objects.requireNonNull(ownerId, "ownerId");
        this.handles = Objects.requireNonNull(handles, "handles");
        this.dispatcher = Objects.requireNonNull(dispatcher, "dispatcher");
        this.pathAndCustomEventCodec = Objects.requireNonNull(pathAndCustomEventCodec, "pathAndCustomEventCodec");
        this.reservedWireTags = Objects.requireNonNull(reservedWireTags, "reservedWireTags");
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
        if (targetType == Charset.class && wireValue instanceof String) {
            return 8;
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
}
