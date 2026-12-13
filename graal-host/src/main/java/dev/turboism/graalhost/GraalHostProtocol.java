package dev.turboism.graalhost;

/**
 * Shared protocol constants, reflective Polyglot member names, and error formatting for the Graal
 * host process.
 */
final class GraalHostProtocol {

    static final int MAX_ERROR_DETAIL_CHARS = 1024;

    static final String TYPE_READY = "READY";
    static final String TYPE_RUN = "RUN";
    static final String TYPE_CANCEL = "CANCEL";
    static final String TYPE_HOST_RESULT = "HOST_RESULT";
    static final String TYPE_HOST_ERROR = "HOST_ERROR";
    static final String TYPE_HOST_CALL = "HOST_CALL";
    static final String TYPE_PING = "PING";
    static final String TYPE_PONG = "PONG";
    static final String TYPE_SHUTDOWN = "SHUTDOWN";
    static final String TYPE_COMPLETE = "COMPLETE";
    static final String TYPE_FAILED = "FAILED";
    static final String TYPE_PROTOCOL_ERROR = "PROTOCOL_ERROR";

    static final String STATUS_SUCCEEDED = "SUCCEEDED";
    static final String STATUS_FAILED = "FAILED";
    static final String STATUS_REJECTED = "REJECTED";
    static final String STATUS_CANCELLED = "CANCELLED";

    static final String FIELD_TYPE = "type";
    static final String FIELD_PROTOCOL_VERSION = "protocolVersion";
    static final String FIELD_GRAAL_AVAILABLE = "graalAvailable";
    static final String FIELD_DETAIL = "detail";
    static final String FIELD_JAVA_VERSION = "javaVersion";
    static final String FIELD_JAVA_VM_NAME = "javaVmName";
    static final String FIELD_EXECUTION_ID = "executionId";
    static final String FIELD_SCRIPT_ID = "scriptId";
    static final String FIELD_SOURCE = "source";
    static final String FIELD_ARGUMENTS = "arguments";
    static final String FIELD_STATUS = "status";
    static final String FIELD_OUTPUT = "output";
    static final String FIELD_CODE = "code";
    static final String FIELD_MESSAGE = "message";
    static final String FIELD_CALL_ID = "callId";
    static final String FIELD_OPERATION = "operation";
    static final String FIELD_PAYLOAD = "payload";
    static final String FIELD_RESULT = "result";

    static final String ERROR_MESSAGE_TOO_LARGE = "MESSAGE_TOO_LARGE";
    static final String ERROR_INVALID_JSON = "INVALID_JSON";
    static final String ERROR_UNKNOWN_MESSAGE = "UNKNOWN_MESSAGE";
    static final String ERROR_INVALID_EXECUTION_ID = "INVALID_EXECUTION_ID";
    static final String ERROR_SCRIPT_TOO_LARGE = "SCRIPT_TOO_LARGE";
    static final String ERROR_INVALID_ARGUMENTS = "INVALID_ARGUMENTS";
    static final String ERROR_DUPLICATE_EXECUTION = "DUPLICATE_EXECUTION";
    static final String ERROR_EXECUTION_QUEUE_FULL = "GRAAL_HOST_EXECUTION_QUEUE_FULL";
    static final String ERROR_EXECUTION_FAILED = "GRAAL_HOST_EXECUTION_FAILED";
    static final String ERROR_SCRIPT_CANCELLED = "SCRIPT_CANCELLED";
    static final String ERROR_SCRIPT_RESOURCE_LIMIT = "SCRIPT_RESOURCE_LIMIT";
    static final String ERROR_HOST_CALL_FAILED = "HOST_CALL_FAILED";
    static final String ERROR_RUNTIME_CLOSED = "GRAAL_RUNTIME_CLOSED";
    static final String ERROR_RUNTIME_UNAVAILABLE = "GRAAL_RUNTIME_UNAVAILABLE";
    static final String ERROR_SCRIPT_EVALUATION_FAILED = "SCRIPT_EVALUATION_FAILED";

    static final String POLYGLOT_METHOD_NEW_BUILDER = "newBuilder";
    static final String POLYGLOT_METHOD_SANDBOX = "sandbox";
    static final String POLYGLOT_METHOD_ENGINE = "engine";
    static final String POLYGLOT_METHOD_OUT = "out";
    static final String POLYGLOT_METHOD_ERR = "err";
    static final String POLYGLOT_METHOD_OPTION = "option";
    static final String POLYGLOT_METHOD_BUILD = "build";
    static final String POLYGLOT_METHOD_GET_BINDINGS = "getBindings";
    static final String POLYGLOT_METHOD_PUT_MEMBER = "putMember";
    static final String POLYGLOT_METHOD_EXECUTE = "execute";
    static final String POLYGLOT_METHOD_AS_STRING = "asString";
    static final String POLYGLOT_METHOD_EVAL = "eval";
    static final String POLYGLOT_METHOD_CLOSE = "close";
    static final String POLYGLOT_METHOD_IS_HOST_EXCEPTION = "isHostException";
    static final String POLYGLOT_METHOD_AS_HOST_EXCEPTION = "asHostException";
    static final String POLYGLOT_METHOD_IS_RESOURCE_EXHAUSTED = "isResourceExhausted";
    static final String POLYGLOT_METHOD_IS_CANCELLED = "isCancelled";

    static final String OBJECT_METHOD_TO_STRING = "toString";
    static final String OBJECT_METHOD_HASH_CODE = "hashCode";
    static final String OBJECT_METHOD_EQUALS = "equals";

    static final String PROP_JAVA_VERSION = "java.version";
    static final String PROP_JAVA_VM_NAME = "java.vm.name";
    static final String UNKNOWN_VALUE = "unknown";

    private GraalHostProtocol() {}

    /** Sanitizes and bounds a failure message for single-line JSON protocol transport. */
    static String safeMessage(final Throwable failure, final String fallback) {
        if (failure == null
                || failure.getMessage() == null
                || failure.getMessage().isBlank()) {
            return fallback;
        }
        final String normalized =
                failure.getMessage().replace('\r', ' ').replace('\n', ' ').trim();
        return normalized.length() <= MAX_ERROR_DETAIL_CHARS
                ? normalized
                : normalized.substring(0, MAX_ERROR_DETAIL_CHARS);
    }
}
