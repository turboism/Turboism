package dev.turboism.plugin.modelimport3d.model;

import java.text.MessageFormat;
import java.util.Objects;

/** Shared value types and localized exception contracts for 3D model imports. */
public final class ModelImportContracts {
    private ModelImportContracts() {}

    /** Summary of triangle decimation applied during preparation. */
    public record OptimizationSummary(
            int sourceTriangles, int outputTriangles, double geometryErrorPixels, double combinedErrorBoundPixels) {}

    /** Summary of planned texture atlas pages for confirmation UI. */
    public record AtlasSummary(int pageCount, int width, int height) {}

    /** Exception marker carrying a localization key and arguments. */
    public interface LocalizedMessageCarrier {
        String messageKey();

        Object[] messageArgs();

        String getMessage();
    }

    /** Localized {@link IllegalStateException} for user-facing import errors. */
    public static final class LocalizedIllegalStateException extends IllegalStateException
            implements LocalizedMessageCarrier {
        private final String key;
        private final Object[] args;

        public LocalizedIllegalStateException(String key, String fallback, Object... args) {
            this(key, null, fallback, args);
        }

        public LocalizedIllegalStateException(String key, Throwable cause, String fallback, Object... args) {
            super(args.length == 0 ? fallback : MessageFormat.format(fallback, args), cause);
            this.key = Objects.requireNonNull(key, "key");
            this.args = args;
        }

        @Override
        public String messageKey() {
            return key;
        }

        @Override
        public Object[] messageArgs() {
            return args;
        }
    }

    /** Localized {@link IllegalArgumentException} for user-facing validation errors. */
    public static final class LocalizedIllegalArgumentException extends IllegalArgumentException
            implements LocalizedMessageCarrier {
        private final String key;
        private final Object[] args;

        public LocalizedIllegalArgumentException(String key, String fallback, Object... args) {
            this(key, null, fallback, args);
        }

        public LocalizedIllegalArgumentException(String key, Throwable cause, String fallback, Object... args) {
            super(args.length == 0 ? fallback : MessageFormat.format(fallback, args), cause);
            this.key = Objects.requireNonNull(key, "key");
            this.args = args;
        }

        @Override
        public String messageKey() {
            return key;
        }

        @Override
        public Object[] messageArgs() {
            return args;
        }
    }
}
