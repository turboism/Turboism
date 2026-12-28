package dev.turboism.plugin.atlasnesting.layout;

/** Expected layout rejection, translated at the plugin boundary without coupling the kernel to UI services. */
public final class NestingFailure extends IllegalArgumentException {
    /** Localization catalog key for this rejection. */
    private final String messageKey;
    /** Format arguments substituted into the localized message. */
    private final Object[] arguments;

    /**
     * Creates a layout rejection mapped to {@code texture-atlas.nesting.error.<code>}.
     *
     * @param code short error code suffix for the plugin localization catalog
     * @param arguments positional substitution values for the localized message
     */
    public NestingFailure(final String code, final Object... arguments) {
        super("Bitmask Nesting: " + code + " " + java.util.Arrays.toString(arguments));
        this.messageKey = "texture-atlas.nesting.error." + code;
        this.arguments = arguments.clone();
    }

    /**
     * Returns the plugin catalog key describing this rejection.
     *
     * @return localization message key
     */
    public String messageKey() {
        return messageKey;
    }

    /**
     * Returns a defensive copy of the values to substitute into the translated message.
     *
     * @return cloned array of message format arguments
     */
    public Object[] arguments() {
        return arguments.clone();
    }
}
