package dev.turboism.adapter.cubism.editor.object;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Coerces native reflective values with caller-supplied failure semantics. */
public final class EditorAuthoringCoercions {
    private static final String EMPTY_MESSAGE = "";

    private EditorAuthoringCoercions() {}

    /**
     * Performs require text on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return require text result
     */
    public static String requireText(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw failure.get();
    }

    /**
     * Performs optional text on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return optional text result
     */
    public static String optionalText(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        throw failure.get();
    }

    /**
     * Performs copy list on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return copy list result
     */
    public static List<?> copyList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return List.copyOf(list);
        }
        throw failure.get();
    }

    /**
     * Performs mutable list on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return mutable list result
     */
    public static List<Object> mutableList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        throw failure.get();
    }

    /**
     * Performs live list on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return live list result
     */
    public static List<?> liveList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return list;
        }
        throw failure.get();
    }

    /**
     * Performs require finite float on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return require finite float result
     */
    public static float requireFiniteFloat(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Float number && Float.isFinite(number)) {
            return number;
        }
        throw failure.get();
    }

    /**
     * Performs require finite number on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return require finite number result
     */
    public static float requireFiniteNumber(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Number number && Float.isFinite(number.floatValue())) {
            return number.floatValue();
        }
        throw failure.get();
    }

    /**
     * Performs require int on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return require int result
     */
    public static int requireInt(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Integer number) {
            return number;
        }
        throw failure.get();
    }

    /**
     * Performs require boolean on the active editor adapter.
     *
     * @param value value
     * @param failure failure
     * @return require boolean result
     */
    public static boolean requireBoolean(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw failure.get();
    }

    /**
     * Performs message or empty on the active editor adapter.
     *
     * @param failure failure
     * @return message or empty result
     */
    public static String messageOrEmpty(final Throwable failure) {
        return failure.getMessage() == null ? EMPTY_MESSAGE : failure.getMessage();
    }

    /**
     * Performs message or class name on the active editor adapter.
     *
     * @param failure failure
     * @return message or class name result
     */
    public static String messageOrClassName(final Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getName() : failure.getMessage();
    }

    /**
     * Performs message or simple name on the active editor adapter.
     *
     * @param failure failure
     * @return message or simple name result
     */
    public static String messageOrSimpleName(final Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
