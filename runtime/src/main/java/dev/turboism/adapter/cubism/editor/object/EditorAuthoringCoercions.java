package dev.turboism.adapter.cubism.editor.object;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Coerces native reflective values with caller-supplied failure semantics. */
public final class EditorAuthoringCoercions {
    private static final String EMPTY_MESSAGE = "";

    private EditorAuthoringCoercions() {}

    public static String requireText(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw failure.get();
    }

    public static String optionalText(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        throw failure.get();
    }

    public static List<?> copyList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return List.copyOf(list);
        }
        throw failure.get();
    }

    public static List<Object> mutableList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        throw failure.get();
    }

    public static List<?> liveList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return list;
        }
        throw failure.get();
    }

    public static float requireFiniteFloat(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Float number && Float.isFinite(number)) {
            return number;
        }
        throw failure.get();
    }

    public static float requireFiniteNumber(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Number number && Float.isFinite(number.floatValue())) {
            return number.floatValue();
        }
        throw failure.get();
    }

    public static int requireInt(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Integer number) {
            return number;
        }
        throw failure.get();
    }

    public static boolean requireBoolean(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw failure.get();
    }

    public static String messageOrEmpty(final Throwable failure) {
        return failure.getMessage() == null ? EMPTY_MESSAGE : failure.getMessage();
    }

    public static String messageOrClassName(final Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getName() : failure.getMessage();
    }

    public static String messageOrSimpleName(final Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
