package dev.turboism.adapter.cubism.editor;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Coerces native reflective values with caller-supplied failure semantics. */
final class EditorAuthoringCoercions {
    private static final String EMPTY_MESSAGE = "";

    private EditorAuthoringCoercions() {}

    static String requireText(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof String text && !text.isBlank()) {
            return text;
        }
        throw failure.get();
    }

    static String optionalText(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value == null) {
            return null;
        }
        if (value instanceof String text) {
            return text;
        }
        throw failure.get();
    }

    static List<?> copyList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return List.copyOf(list);
        }
        throw failure.get();
    }

    static List<Object> mutableList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        throw failure.get();
    }

    static List<?> liveList(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof List<?> list) {
            return list;
        }
        throw failure.get();
    }

    static float requireFiniteFloat(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Float number && Float.isFinite(number)) {
            return number;
        }
        throw failure.get();
    }

    static float requireFiniteNumber(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Number number && Float.isFinite(number.floatValue())) {
            return number.floatValue();
        }
        throw failure.get();
    }

    static int requireInt(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Integer number) {
            return number;
        }
        throw failure.get();
    }

    static boolean requireBoolean(final Object value, final Supplier<? extends RuntimeException> failure) {
        if (value instanceof Boolean flag) {
            return flag;
        }
        throw failure.get();
    }

    static String messageOrEmpty(final Throwable failure) {
        return failure.getMessage() == null ? EMPTY_MESSAGE : failure.getMessage();
    }

    static String messageOrClassName(final Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getName() : failure.getMessage();
    }

    static String messageOrSimpleName(final Throwable failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }
}
