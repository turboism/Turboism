package dev.turboism.sdk.ui;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import javax.imageio.ImageIO;

final class UiContracts {

    static final int MAX_PNG_BYTES = 1024 * 1024;
    static final byte[] PNG_SIGNATURE = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};

    static final int MAX_ACTION_LABEL_LENGTH = 64;
    static final int MAX_ID_LENGTH = 128;
    static final int MAX_LABEL_LENGTH = 128;
    static final int MAX_TITLE_LENGTH = 256;
    static final int MAX_URL_LENGTH = 2_048;
    static final int MAX_TEXT_VALUE_LENGTH = 4_096;

    static final int MAX_ACTIONS = 4;
    static final int MAX_DETAIL_ROWS = 12;
    static final int MAX_FIELD_OPTIONS = 32;
    static final int MAX_FIELDS = 64;
    static final int MAX_CHOICES = 128;

    private UiContracts() {}

    static String requireText(final String value, final String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    static String requireBoundedText(final String value, final String name, final int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must be bounded non-blank text");
        }
        return value;
    }

    static String requireRangeText(final String value, final String name, final int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.isBlank() || value.length() > maxLength) {
            throw new IllegalArgumentException(name + " must contain 1-" + maxLength + " characters");
        }
        return value;
    }

    static String requireLengthAtMost(final String value, final String name, final int maxLength) {
        Objects.requireNonNull(value, name);
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(name + " exceeds " + maxLength + " characters");
        }
        return value;
    }

    static List<PanelView> immutableChildren(final List<PanelView> children) {
        final List<PanelView> snapshot = List.copyOf(Objects.requireNonNull(children, "children"));
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("children must not be empty");
        }
        return snapshot;
    }

    static byte[] checkedPngBytes(final byte[] value) {
        final byte[] pngBytes = Objects.requireNonNull(value, "pngBytes").clone();
        if (pngBytes.length == 0 || pngBytes.length > MAX_PNG_BYTES) {
            throw new IllegalArgumentException("pngBytes must contain between 1 and " + MAX_PNG_BYTES + " bytes");
        }
        if (pngBytes.length < PNG_SIGNATURE.length) {
            throw new IllegalArgumentException("pngBytes must start with the PNG signature");
        }
        for (int index = 0; index < PNG_SIGNATURE.length; index++) {
            if (pngBytes[index] != PNG_SIGNATURE[index]) {
                throw new IllegalArgumentException("pngBytes must start with the PNG signature");
            }
        }
        try {
            final var decoded = ImageIO.read(new ByteArrayInputStream(pngBytes));
            if (decoded == null || decoded.getWidth() < 1 || decoded.getHeight() < 1) {
                throw new IllegalArgumentException("pngBytes must be a readable PNG");
            }
        } catch (IOException failure) {
            throw new IllegalArgumentException("pngBytes must be a readable PNG", failure);
        }
        return pngBytes;
    }

    static List<PanelView.Option> checkedSelectOptions(final List<PanelView.Option> options) {
        final List<PanelView.Option> snapshot = List.copyOf(Objects.requireNonNull(options, "options"));
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("options must not be empty");
        }
        final HashSet<String> values = new HashSet<>();
        for (PanelView.Option option : snapshot) {
            Objects.requireNonNull(option, "option");
            if (!values.add(option.value())) {
                throw new IllegalArgumentException("option values must be unique");
            }
        }
        return snapshot;
    }

    static String requireSelectedOption(final List<PanelView.Option> options, final String selectedValue) {
        final String selected = requireText(selectedValue, "selectedValue");
        for (PanelView.Option option : options) {
            if (option.value().equals(selected)) {
                return selected;
            }
        }
        throw new IllegalArgumentException("selectedValue must identify an option");
    }

    static List<PanelView.SeriesSpec> checkedChartSeries(final List<PanelView.SeriesSpec> series) {
        final List<PanelView.SeriesSpec> snapshot = List.copyOf(Objects.requireNonNull(series, "series"));
        if (snapshot.isEmpty()) {
            throw new IllegalArgumentException("series must not be empty");
        }
        final HashSet<String> names = new HashSet<>();
        for (PanelView.SeriesSpec spec : snapshot) {
            Objects.requireNonNull(spec, "series entry");
            if (!names.add(spec.name())) {
                throw new IllegalArgumentException("series names must be unique");
            }
        }
        return snapshot;
    }

    static final int MAX_DISPLAY_DIMENSION = 4096;

    static void requireFontScale(final float fontScale) {
        if (Float.isNaN(fontScale) || fontScale < 0.5f || fontScale > 3.0f) {
            throw new IllegalArgumentException("fontScale must be between 0.5 and 3.0");
        }
    }

    static void requireInlineLabelMatch(
            final String text, final String textFieldName, final UiInlineLabel inlineLabel) {
        if (inlineLabel != null && !text.equals(inlineLabel.fallbackText())) {
            throw new IllegalArgumentException(textFieldName + " must equal inlineLabel.fallbackText()");
        }
    }

    static UiInlineLabel requireInlineLabel(final UiInlineLabel value) {
        return Objects.requireNonNull(value, "inlineLabel");
    }

    static void requireDisplayDimension(final int value, final String name) {
        if (value < 1 || value > MAX_DISPLAY_DIMENSION) {
            throw new IllegalArgumentException(name + " must be between 1 and " + MAX_DISPLAY_DIMENSION);
        }
    }

    static void requireInset(final int value, final String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be non-negative");
        }
    }

    static void requireGridColumns(final int columns) {
        if (columns < 1 || columns > 12) {
            throw new IllegalArgumentException("columns must be between 1 and 12");
        }
    }

    static void requirePreferredDimensions(final int preferredWidth, final int preferredHeight) {
        if (preferredWidth < 0 || preferredHeight < 0) {
            throw new IllegalArgumentException("preferred dimensions must be non-negative");
        }
    }

    static void requireChartMaxPoints(final int maxPoints) {
        if (maxPoints < 2) {
            throw new IllegalArgumentException("maxPoints must be at least 2");
        }
    }
}
