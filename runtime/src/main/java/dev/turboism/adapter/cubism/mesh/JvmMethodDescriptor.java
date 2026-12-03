package dev.turboism.adapter.cubism.mesh;

/**
 * Reads a JVM method descriptor shape without an ASM dependency.
 *
 * <p>A data profile states selector facts and validates them, so it must not pull a bytecode
 * library into its class-loading path. These readers answer the three questions a selector gate
 * asks: how many arguments a descriptor takes, whether it takes exactly one object, and whether it
 * returns {@code void}.</p>
 */
final class JvmMethodDescriptor {

    private static final char PARAMETERS_OPEN = '(';
    private static final char PARAMETERS_CLOSE = ')';
    private static final char OBJECT_PREFIX = 'L';
    private static final char ARRAY_PREFIX = '[';
    private static final char VOID_TYPE = 'V';
    private static final char OBJECT_SUFFIX = ';';

    private JvmMethodDescriptor() {}

    /**
     * Counts the arguments one method descriptor declares.
     *
     * @param descriptor JVM method descriptor
     * @return the argument count
     * @throws IllegalArgumentException when the descriptor is not a well-formed method descriptor
     */
    static int parameterCount(final String descriptor) {
        final int close = parametersEnd(descriptor);
        int count = 0;
        int index = 1;
        while (index < close) {
            index = skipType(descriptor, index, close);
            count++;
        }
        return count;
    }

    /**
     * Reports whether one method descriptor declares exactly one object argument.
     *
     * @param descriptor JVM method descriptor
     * @return {@code true} when the only argument is a reference type
     * @throws IllegalArgumentException when the descriptor is not a well-formed method descriptor
     */
    static boolean hasSingleObjectParameter(final String descriptor) {
        final int close = parametersEnd(descriptor);
        return close - 1 > 0 && descriptor.charAt(1) == OBJECT_PREFIX && skipType(descriptor, 1, close) == close;
    }

    /**
     * Reports whether one method descriptor returns {@code void}.
     *
     * @param descriptor JVM method descriptor
     * @return {@code true} when the return type is {@code V}
     * @throws IllegalArgumentException when the descriptor is not a well-formed method descriptor
     */
    static boolean returnsVoid(final String descriptor) {
        final int close = parametersEnd(descriptor);
        return close == descriptor.length() - 2 && descriptor.charAt(close + 1) == VOID_TYPE;
    }

    /**
     * Locates the argument-list terminator and rejects a descriptor without one.
     *
     * @param descriptor JVM method descriptor
     * @return index of the closing parenthesis
     * @throws IllegalArgumentException when the descriptor is not a well-formed method descriptor
     */
    private static int parametersEnd(final String descriptor) {
        if (descriptor == null
                || descriptor.length() < 3
                || descriptor.charAt(0) != PARAMETERS_OPEN
                || descriptor.indexOf(PARAMETERS_CLOSE) < 0) {
            throw new IllegalArgumentException("not a JVM method descriptor: " + descriptor);
        }
        return descriptor.indexOf(PARAMETERS_CLOSE);
    }

    /**
     * Advances past one argument or return type.
     *
     * @param descriptor JVM method descriptor
     * @param index position of the type's first character
     * @param close index of the closing parenthesis that bounds the argument list
     * @return position after the type
     * @throws IllegalArgumentException when the type is malformed or crosses the argument-list end
     */
    private static int skipType(final String descriptor, final int index, final int close) {
        if (index >= close) {
            throw new IllegalArgumentException("truncated JVM method descriptor: " + descriptor);
        }
        final char marker = descriptor.charAt(index);
        if (marker == ARRAY_PREFIX) {
            return skipType(descriptor, index + 1, close);
        }
        if (marker == OBJECT_PREFIX) {
            final int end = descriptor.indexOf(OBJECT_SUFFIX, index);
            if (end < 0 || end >= close) {
                throw new IllegalArgumentException("unterminated object type in descriptor: " + descriptor);
            }
            return end + 1;
        }
        if (marker == PARAMETERS_CLOSE) {
            throw new IllegalArgumentException("unexpected argument-list end in descriptor: " + descriptor);
        }
        return index + 1;
    }
}
