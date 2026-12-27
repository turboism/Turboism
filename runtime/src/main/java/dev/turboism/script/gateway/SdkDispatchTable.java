package dev.turboism.script.gateway;

/**
 * Runtime contract between the Python SDK gateway and the compile-time generated static SDK
 * dispatch table ({@code GeneratedSdkDispatcher}).
 *
 * <p>Every admitted {@code dev.turboism.sdk.*} public constructor and method receives a dense
 * non-negative {@code methodId} at build time. Invocations route through direct static switch
 * blocks without runtime reflection lookup or arbitrary class resolution outside the SDK boundary.</p>
 */
public interface SdkDispatchTable {

    /**
     * Invokes the SDK method or constructor assigned to {@code methodId}.
     *
     * @param methodId build-time assigned method identifier
     * @param receiver bound SDK receiver instance, or {@code null} for static methods and constructors
     * @param args marshaled Java arguments matching the target parameter list
     * @param bridge marshaling bridge for coercing values, callbacks, and record snapshots
     * @return raw Java return value (or {@code null} for {@code void} methods)
     * @throws Exception if the invoked SDK method throws or {@code methodId} is invalid
     */
    Object invoke(int methodId, Object receiver, Object[] args, SdkValueBridge bridge) throws Exception;

    /**
     * Returns whether {@code methodId} requires host UI / Swing EDT thread affinity.
     *
     * @param methodId build-time assigned method identifier
     * @return {@code true} when execution must run on the Cubism Editor UI thread
     */
    boolean requiresUiThread(int methodId);

    /**
     * Returns whether {@code methodId} must not execute on the host UI / Swing EDT thread.
     *
     * <p>Implementations must fail closed and return {@code false} for negative, out-of-bounds, or
     * unmapped method identifiers.</p>
     *
     * @param methodId build-time assigned method identifier
     * @return {@code true} when execution is forbidden on the Swing EDT and must run off-EDT
     */
    default boolean forbidsUiThread(final int methodId) {
        return false;
    }

    /**
     * Returns whether {@code methodId} is classified as a read-only SDK operation at build time.
     *
     * <p>Implementations must fail closed and return {@code false} for negative, out-of-bounds, or
     * unmapped method identifiers.</p>
     *
     * @param methodId build-time assigned method identifier
     * @return {@code true} when execution does not mutate Cubism model or host state
     */
    default boolean isReadOnly(final int methodId) {
        return false;
    }

    /**
     * Returns the Java member name (or {@code "<init>"}) assigned to {@code methodId}.
     *
     * @param methodId build-time assigned method identifier
     * @return Java method name, or {@code ""} when {@code methodId} is out of bounds
     */
    String memberName(int methodId);

    /**
     * Returns the canonical binary class name owning the member assigned to {@code methodId}
     * (e.g. {@code dev.turboism.sdk.cubism.export.RuntimeExportPreflightEngine}).
     *
     * <p>Implementations must return {@code ""} for negative, out-of-bounds, or unmapped method
     * identifiers.</p>
     *
     * @param methodId build-time assigned method identifier
     * @return canonical owner binary name, or {@code ""} when {@code methodId} is out of bounds
     */
    default String ownerBinaryName(final int methodId) {
        return "";
    }

    /**
     * Returns whether {@code methodId} represents a static method or static field getter.
     *
     * <p>Implementations must fail closed and return {@code false} for negative, out-of-bounds, or
     * unmapped method identifiers as well as instance methods and constructors.</p>
     *
     * @param methodId build-time assigned method identifier
     * @return {@code true} when {@code methodId} is a static member invocation
     */
    default boolean isStaticCall(final int methodId) {
        return false;
    }

    /**
     * Resolves a {@code methodId} by canonical binary owner name, Java member name, and parameter
     * arity when dynamic overload resolution is requested.
     *
     * @param ownerBinaryName public SDK class binary name (e.g. {@code dev.turboism.sdk.plugin.PluginContext})
     * @param memberName Java method name or {@code "<init>"}
     * @param args wire arguments used to score candidate overloads
     * @param bridge value bridge for type compatibility scoring
     * @return resolved {@code methodId}, or {@code -1} if no matching member exists
     */
    int resolveMethodId(String ownerBinaryName, String memberName, Object[] args, SdkValueBridge bridge);

    /**
     * Resolves a {@code methodId} by canonical binary owner name, Java member name, and exact
     * erased parameter types from the dispatch table's overload metadata.
     *
     * @param ownerBinaryName public SDK class binary name (e.g. {@code dev.turboism.sdk.cubism.owproject.OwProjectService})
     * @param memberName Java method name or {@code "<init>"}
     * @param parameterTypes exact erased parameter types in declaration order
     * @return matching {@code methodId}, or {@code -1} if no matching member exists or unsupported
     */
    default int resolveMethodId(
            final String ownerBinaryName, final String memberName, final Class<?>... parameterTypes) {
        return -1;
    }

    /**
     * Serializes a public SDK {@link Record} value into a field map without reflection if the type
     * is an admitted SDK record, or returns {@code null} when {@code value} is not an SDK record.
     *
     * @param value candidate Java object
     * @param bridge value bridge for recursive field encoding
     * @return wire map representation, or {@code null}
     * @throws Exception if a record accessor fails
     */
    Object tryEncodeRecord(Object value, SdkValueBridge bridge) throws Exception;

    /**
     * Reconstructs a public SDK {@link Record} or {@link Enum} from its canonical binary type name
     * and wire representation.
     *
     * @param binaryTypeName public SDK binary name
     * @param wirePayload enum constant name or record field map
     * @param bridge value bridge for recursive component decoding
     * @return reconstructed SDK value
     * @throws Exception if {@code binaryTypeName} is not an admitted SDK record/enum or fields are invalid
     */
    Object decodeValueType(String binaryTypeName, Object wirePayload, SdkValueBridge bridge) throws Exception;

    /**
     * Resolves a public SDK {@link Class} token by canonical binary name, strictly rejecting every
     * non-SDK or window-internal class name.
     *
     * @param binaryTypeName requested class binary name
     * @return admitted public SDK {@link Class} object
     */
    Class<?> resolveSdkClass(String binaryTypeName);

    /**
     * Returns the deterministic SHA-256 hex digest over this dispatch table's ordered canonical
     * member keys, or {@code ""} when this implementation does not publish a table fingerprint.
     *
     * @return lowercase hex SHA-256 dispatch-table fingerprint, or {@code ""} when unavailable
     */
    default String tableHash() {
        return "";
    }

    /**
     * Resolves a host {@code methodId} from a canonical member signature key of the form
     * {@code "<ownerBinary>#<memberName>:<descriptor>:<M|F>"}.
     *
     * @param memberKey canonical member signature key received during table synchronization
     * @return matching host {@code methodId}, or {@code -1} when absent from this runtime
     */
    default int resolveMethodIdByKey(final String memberKey) {
        return -1;
    }
}
