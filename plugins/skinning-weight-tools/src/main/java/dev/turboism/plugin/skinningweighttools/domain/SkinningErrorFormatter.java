package dev.turboism.plugin.skinningweighttools.domain;

import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.function.Function;

/**
 * Translates {@link dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService} exceptions into
 * localized, actionable diagnostic messages for the workbench UI.
 */
public final class SkinningErrorFormatter {

    private SkinningErrorFormatter() {}

    /**
     * Formats an exception thrown during weight transfer or cleanup into a readable localized
     * message with remediation guidance.
     *
     * @param error thrown exception
     * @param text localization lookup function
     * @return formatted error message
     */
    public static String format(final Throwable error, final Function<String, String> text) {
        Objects.requireNonNull(error, "error");
        Objects.requireNonNull(text, "text");

        final String detail = error.getMessage() == null || error.getMessage().isBlank()
                ? error.getClass().getSimpleName()
                : error.getMessage();

        if (error instanceof EmptyVertexWeightsException emptyEx) {
            return MessageFormat.format(text.apply("error.emptyVertexWeights"), emptyEx.vertexIndex(), detail);
        }
        if (error instanceof BudgetExceededException) {
            return MessageFormat.format(text.apply("error.budgetExceeded"), detail);
        }
        if (error instanceof UnsupportedOperationException) {
            return MessageFormat.format(text.apply("error.serviceUnavailable"), detail);
        }
        if (error instanceof IllegalArgumentException) {
            return MessageFormat.format(text.apply("error.invalidInput"), detail);
        }
        return MessageFormat.format(text.apply("error.operationFailed"), detail);
    }
}
