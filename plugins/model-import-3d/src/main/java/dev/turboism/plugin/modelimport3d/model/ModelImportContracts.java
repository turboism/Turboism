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
        /**
         * Returns or handles message key.
         *
         * @return the message key result
         */
        String messageKey();

        /**
         * Returns or handles message args.
         *
         * @return the message args result
         */
        Object[] messageArgs();

        /**
         * Returns or handles get message.
         *
         * @return the get message result
         */
        String getMessage();
    }

    /** Localized {@link IllegalStateException} for user-facing import errors. */
    public static final class LocalizedIllegalStateException extends IllegalStateException
            implements LocalizedMessageCarrier {
        /** Message bundle key for the localized error text. */
        private final String key;

        /** Format arguments for the localized message. */
        private final Object[] args;

        /**
         * Creates a new {@code LocalizedIllegalStateException} instance.
         *
         * @param key the key
         * @param fallback the fallback
         * @param args the args
         */
        public LocalizedIllegalStateException(String key, String fallback, Object... args) {
            this(key, null, fallback, args);
        }

        /**
         * Creates a new {@code LocalizedIllegalStateException} instance.
         *
         * @param key the key
         * @param cause the cause
         * @param fallback the fallback
         * @param args the args
         */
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
        /** Message bundle key for the localized error text. */
        private final String key;

        /** Format arguments for the localized message. */
        private final Object[] args;

        /**
         * Creates a new {@code LocalizedIllegalArgumentException} instance.
         *
         * @param key the key
         * @param fallback the fallback
         * @param args the args
         */
        public LocalizedIllegalArgumentException(String key, String fallback, Object... args) {
            this(key, null, fallback, args);
        }

        /**
         * Creates a new {@code LocalizedIllegalArgumentException} instance.
         *
         * @param key the key
         * @param cause the cause
         * @param fallback the fallback
         * @param args the args
         */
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
