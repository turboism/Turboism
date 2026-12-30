package dev.turboism.plugin.animationcurvetools.domain;

import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import java.text.MessageFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * Formats structured {@link AnimationTimelineEditIssue}, {@link AnimationTimelineEditException},
 * and {@link UnsupportedOperationException} diagnostics into localized, actionable text for the
 * workbench UI.
 */
public final class TimelineIssueFormatter {

    private TimelineIssueFormatter() {}

    /**
     * Formats a list of preflight validation issues into multi-line user-facing bullet points.
     *
     * @param issues preflight validation issues
     * @param text localization resolver
     * @return formatted issue summary
     */
    public static String formatIssues(
            final List<AnimationTimelineEditIssue> issues, final Function<String, String> text) {
        Objects.requireNonNull(issues, "issues");
        Objects.requireNonNull(text, "text");
        if (issues.isEmpty()) {
            return "";
        }
        final StringBuilder sb = new StringBuilder();
        for (final AnimationTimelineEditIssue issue : issues) {
            if (!sb.isEmpty()) {
                sb.append('\n');
            }
            sb.append("• ").append(formatIssue(issue, text));
        }
        return sb.toString();
    }

    /**
     * Formats one {@link AnimationTimelineEditIssue} with localized issue category and frame/target
     * context.
     *
     * @param issue validation issue
     * @param text localization resolver
     * @return formatted single-line description
     */
    public static String formatIssue(final AnimationTimelineEditIssue issue, final Function<String, String> text) {
        Objects.requireNonNull(issue, "issue");
        Objects.requireNonNull(text, "text");
        final String codeLabel = text.apply("issue.code." + issue.code().name().toLowerCase(java.util.Locale.ROOT));
        final StringBuilder details = new StringBuilder();
        issue.trackGuid()
                .ifPresent(guid -> details.append(" [track=").append(guid).append(']'));
        issue.attributeGuid()
                .ifPresent(guid -> details.append(" [attr=").append(guid).append(']'));
        if (issue.sourceFrame().isPresent()) {
            details.append(" [src=").append(issue.sourceFrame().getAsInt()).append(']');
        }
        if (issue.targetFrame().isPresent()) {
            details.append(" [dst=").append(issue.targetFrame().getAsInt()).append(']');
        }
        return MessageFormat.format(
                text.apply("issue.line"), codeLabel, details.toString().trim(), issue.message());
    }

    /**
     * Formats an {@link AnimationTimelineEditException} into a localized actionable error block.
     *
     * @param exception timeline edit validation exception
     * @param text localization resolver
     * @return formatted error text
     */
    public static String formatEditException(
            final AnimationTimelineEditException exception, final Function<String, String> text) {
        Objects.requireNonNull(exception, "exception");
        Objects.requireNonNull(text, "text");
        return text.apply("error.timelineEditHeader") + "\n" + formatIssues(exception.issues(), text);
    }

    /**
     * Formats an {@link UnsupportedOperationException} indicating a missing host write contract.
     *
     * @param exception unsupported operation exception
     * @param text localization resolver
     * @return formatted degradation guidance
     */
    public static String formatUnsupported(
            final UnsupportedOperationException exception, final Function<String, String> text) {
        Objects.requireNonNull(exception, "exception");
        Objects.requireNonNull(text, "text");
        final String reason =
                exception.getMessage() == null || exception.getMessage().isBlank()
                        ? text.apply("error.hostContractMissingFallback")
                        : exception.getMessage();
        return MessageFormat.format(text.apply("error.unsupportedContract"), reason);
    }
}
