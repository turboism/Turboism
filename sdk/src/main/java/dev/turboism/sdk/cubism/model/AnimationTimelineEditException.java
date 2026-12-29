package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Structured validation exception thrown when a scene-level timeline edit (such as
 * {@link AnimationScene#retimeSelection(AnimationSelectionRetimeRequest)} or
 * {@link AnimationScene#pasteKeysWithCurves(AnimationBezierKeyPasteRequest)}) fails preflight
 * validation before opening a native Undo transaction.
 */
@CubismEditor
public final class AnimationTimelineEditException extends IllegalArgumentException {

    private static final long serialVersionUID = 1L;

    /** Preflight validation issues attached to this exception. */
    private final transient List<AnimationTimelineEditIssue> issues;

    /**
     * Creates a new {@code AnimationTimelineEditException} with one or more structured issues.
     *
     * @param issues non-empty list of preflight validation issues
     * @throws NullPointerException when {@code issues} or any element is {@code null}
     * @throws IllegalArgumentException when {@code issues} is empty
     */
    public AnimationTimelineEditException(final List<AnimationTimelineEditIssue> issues) {
        super(formatMessage(issues));
        this.issues = List.copyOf(issues);
    }

    /**
     * Returns the immutable non-empty list of preflight validation issues.
     *
     * @return preflight validation issues
     */
    public List<AnimationTimelineEditIssue> issues() {
        return issues;
    }

    private static String formatMessage(final List<AnimationTimelineEditIssue> issues) {
        Objects.requireNonNull(issues, "issues");
        if (issues.isEmpty()) {
            throw new IllegalArgumentException("issues must not be empty");
        }
        for (final AnimationTimelineEditIssue issue : issues) {
            Objects.requireNonNull(issue, "issue");
        }
        final String summary = issues.stream()
                .limit(5)
                .map(issue -> {
                    final StringBuilder sb = new StringBuilder();
                    sb.append('[').append(issue.code()).append(']');
                    issue.attributeGuid().ifPresent(guid -> sb.append(" attr=").append(guid));
                    issue.trackGuid().ifPresent(guid -> sb.append(" track=").append(guid));
                    if (issue.sourceFrame().isPresent()) {
                        sb.append(" src=").append(issue.sourceFrame().getAsInt());
                    }
                    if (issue.targetFrame().isPresent()) {
                        sb.append(" dst=").append(issue.targetFrame().getAsInt());
                    }
                    sb.append(": ").append(issue.message());
                    return sb.toString();
                })
                .collect(Collectors.joining("; "));
        if (issues.size() > 5) {
            return "Timeline preflight validation failed (" + issues.size() + " issues): " + summary + "; ...";
        }
        return "Timeline preflight validation failed (" + issues.size() + " issue" + (issues.size() == 1 ? "" : "s")
                + "): " + summary;
    }
}
