package dev.turboism.script.gateway;

/**
 * Bidirectional marshaling bridge passed to the generated {@link SdkDispatchTable} for coercing
 * wire values, object handles, shared-memory numerical arrays, and reverse Python callbacks.
 */
public interface SdkValueBridge {

    /**
     * Converts a decoded MessagePack wire value into the target Java parameter type.
     *
     * @param <T> expected Java type
     * @param wireValue decoded wire payload
     * @param targetType expected Java parameter {@link Class}
     * @return coerced Java argument
     * @throws Exception if coercion fails or a handle/type is unauthorized
     */
    <T> T fromWire(Object wireValue, Class<T> targetType) throws Exception;

    /**
     * Converts a decoded MessagePack wire value into the target Java parameter type using a
     * build-time generic type descriptor to coerce parameterized container elements.
     *
     * @param wireValue decoded wire payload
     * @param targetType static generic type descriptor describing the expected Java type
     * @return coerced Java argument
     * @throws Exception if coercion fails or a handle/type is unauthorized
     */
    Object fromWire(Object wireValue, SdkTypeDescriptor targetType) throws Exception;

    /**
     * Encodes a Java return value into its three-tier MessagePack wire representation (value
     * snapshot, remote object handle, or shared-memory buffer slice).
     *
     * @param javaValue Java value returned by an SDK call
     * @return MessagePack-compatible wire object
     * @throws Exception if serialization fails
     */
    Object toWire(Object javaValue) throws Exception;

    /**
     * Scores how well {@code wireValue} matches {@code targetType} for overload disambiguation.
     *
     * @param wireValue candidate wire argument
     * @param targetType candidate Java parameter type
     * @return non-negative compatibility score, or {@code -1} when incompatible
     */
    int compatibilityScore(Object wireValue, Class<?> targetType);
}
