package dev.turboism.plugin.acp;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;
import javax.swing.Timer;

/**
 * Tracks staggered per-character typewriter fade-in spans by document offset so streamed agent
 * text reveals smoothly during painting without delaying or mutating StyledDocument content.
 */
final class AcpTextFadeTracker {
    static final float FULL_ALPHA = 1.0F;
    private static final float ZERO_ALPHA = 0.0F;
    private static final float MIN_VISIBLE_ALPHA = 0.004F;
    private static final float ALPHA_MERGE_TOLERANCE = 0.02F;
    private static final long NANOS_PER_MILLI = 1_000_000L;
    private static final long BASE_CHAR_STAGGER_NANOS = 14L * NANOS_PER_MILLI;
    private static final long MAX_REVEAL_HORIZON_NANOS = 380L * NANOS_PER_MILLI;
    private static final long MIN_BURST_BUDGET_NANOS = 48L * NANOS_PER_MILLI;

    private final LongSupplier clock;
    private final Runnable onFrame;
    private final Timer timer;
    private final List<FadeSpan> spans = new ArrayList<>();
    private long revealCursorNanos = Long.MIN_VALUE;
    private int minActiveOffset = Integer.MAX_VALUE;
    private int maxActiveOffset = Integer.MIN_VALUE;

    AcpTextFadeTracker(final Runnable onFrame) {
        this(System::nanoTime, onFrame);
    }

    AcpTextFadeTracker(final LongSupplier clock, final Runnable onFrame) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.onFrame = Objects.requireNonNull(onFrame, "onFrame");
        // ast-grep-ignore: no-repeating-swing-timer (text fade-in animation timer)
        this.timer = new Timer(AcpMotion.FRAME_INTERVAL_MS, ignored -> step());
        this.timer.setCoalesce(true);
    }

    /**
     * Registers a newly appended document range {@code [startOffset, endOffset)} for typewriter
     * fade-in. When {@code stagger} is false (e.g. Reduce Motion), all characters fade together.
     */
    void addSpan(final int startOffset, final int endOffset, final int durationMs, final boolean stagger) {
        final int length = endOffset - startOffset;
        if (length <= 0 || durationMs <= 0) {
            return;
        }
        final long now = clock.getAsLong();
        pruneExpired(now);
        trimOverlap(startOffset, endOffset);
        final long durationNanos = durationMs * NANOS_PER_MILLI;
        final long startNanos;
        final long charDelayNanos;
        if (stagger) {
            startNanos = revealCursorNanos == Long.MIN_VALUE ? now : Math.max(now, revealCursorNanos);
            final long queuedNanos = Math.max(0L, startNanos - now);
            final long remainingBudget = Math.max(MIN_BURST_BUDGET_NANOS, MAX_REVEAL_HORIZON_NANOS - queuedNanos);
            charDelayNanos = Math.min(BASE_CHAR_STAGGER_NANOS, Math.max(1L, remainingBudget / length));
            revealCursorNanos = startNanos + charDelayNanos * length;
        } else {
            startNanos = now;
            charDelayNanos = 0L;
            revealCursorNanos = now;
        }
        insertSorted(new FadeSpan(startOffset, endOffset, startNanos, charDelayNanos, durationNanos));
        recomputeBounds();
        if (!timer.isRunning()) {
            timer.start();
        }
        onFrame.run();
    }

    /** Clamps spans at or after {@code entryStart} when incremental Markdown re-render shortens text. */
    void clampEntryEnd(final int entryStart, final int maxEndOffset) {
        if (spans.isEmpty()) {
            return;
        }
        boolean changed = false;
        for (int index = spans.size() - 1; index >= 0; index--) {
            final FadeSpan span = spans.get(index);
            if (span.endOffset <= entryStart) {
                continue;
            }
            if (span.startOffset >= maxEndOffset) {
                spans.remove(index);
                changed = true;
            } else if (span.endOffset > maxEndOffset) {
                spans.set(
                        index,
                        new FadeSpan(
                                span.startOffset,
                                maxEndOffset,
                                span.startNanos,
                                span.charDelayNanos,
                                span.durationNanos));
                changed = true;
            }
        }
        if (changed) {
            recomputeBounds();
            if (spans.isEmpty()) {
                timer.stop();
            }
        }
    }

    /** Shifts active spans at or after {@code fromOffset} when earlier document entries resize. */
    void shiftFrom(final int fromOffset, final int delta) {
        if (delta == 0 || spans.isEmpty()) {
            return;
        }
        for (int index = spans.size() - 1; index >= 0; index--) {
            final FadeSpan span = spans.get(index);
            if (span.endOffset <= fromOffset) {
                continue;
            }
            final int shiftedStart = Math.max(0, span.startOffset + delta);
            final int shiftedEnd = Math.max(shiftedStart, span.endOffset + delta);
            if (shiftedEnd <= shiftedStart) {
                spans.remove(index);
            } else {
                spans.set(
                        index,
                        new FadeSpan(
                                shiftedStart, shiftedEnd, span.startNanos, span.charDelayNanos, span.durationNanos));
            }
        }
        recomputeBounds();
        if (spans.isEmpty()) {
            timer.stop();
        }
    }

    /** Clears all active fade spans and stops the repaint timer. */
    void clear() {
        spans.clear();
        revealCursorNanos = Long.MIN_VALUE;
        minActiveOffset = Integer.MAX_VALUE;
        maxActiveOffset = Integer.MIN_VALUE;
        timer.stop();
    }

    boolean hasActiveFades() {
        return !spans.isEmpty();
    }

    /** Fast-path intersection test for views to skip fade slicing when unaffected. */
    boolean intersects(final int viewStart, final int viewEnd) {
        return !spans.isEmpty() && viewEnd > minActiveOffset && viewStart < maxActiveOffset;
    }

    /** Partitions {@code [viewStart, viewEnd)} into contiguous segments with resolved opacity. */
    void collectSegments(final int viewStart, final int viewEnd, final List<FadeSegment> target) {
        target.clear();
        if (viewEnd <= viewStart) {
            return;
        }
        if (!intersects(viewStart, viewEnd)) {
            target.add(new FadeSegment(viewStart, viewEnd, FULL_ALPHA));
            return;
        }
        final long now = clock.getAsLong();
        int cursor = viewStart;
        for (FadeSpan span : spans) {
            if (span.endOffset <= viewStart) {
                continue;
            }
            if (span.startOffset >= viewEnd) {
                break;
            }
            final int overlapStart = Math.max(cursor, span.startOffset);
            if (overlapStart > cursor) {
                appendSegment(target, cursor, overlapStart, FULL_ALPHA);
            }
            final int overlapEnd = Math.min(viewEnd, span.endOffset);
            if (overlapEnd > overlapStart) {
                collectSpanSegments(span, overlapStart, overlapEnd, now, target);
                cursor = overlapEnd;
            }
        }
        if (cursor < viewEnd) {
            appendSegment(target, cursor, viewEnd, FULL_ALPHA);
        }
    }

    /** Advances one frame, pruning finished spans and requesting repaint; safe to call in tests. */
    void step() {
        if (spans.isEmpty()) {
            timer.stop();
            return;
        }
        pruneExpired(clock.getAsLong());
        recomputeBounds();
        if (spans.isEmpty()) {
            timer.stop();
        }
        onFrame.run();
    }

    static boolean isVisible(final float alpha) {
        return alpha >= MIN_VISIBLE_ALPHA;
    }

    private void collectSpanSegments(
            final FadeSpan span,
            final int overlapStart,
            final int overlapEnd,
            final long nowNanos,
            final List<FadeSegment> target) {
        if (span.charDelayNanos <= 0L) {
            appendSegment(target, overlapStart, overlapEnd, charAlpha(span, overlapStart, nowNanos));
            return;
        }
        int runStart = overlapStart;
        float runAlpha = charAlpha(span, overlapStart, nowNanos);
        for (int offset = overlapStart + 1; offset < overlapEnd; offset++) {
            final float nextAlpha = charAlpha(span, offset, nowNanos);
            if (!canMergeAlpha(runAlpha, nextAlpha)) {
                appendSegment(target, runStart, offset, runAlpha);
                runStart = offset;
                runAlpha = nextAlpha;
            }
        }
        appendSegment(target, runStart, overlapEnd, runAlpha);
    }

    private static boolean canMergeAlpha(final float a, final float b) {
        if (a <= ZERO_ALPHA && b <= ZERO_ALPHA) {
            return true;
        }
        if (a >= FULL_ALPHA && b >= FULL_ALPHA) {
            return true;
        }
        return a > ZERO_ALPHA
                && b > ZERO_ALPHA
                && a < FULL_ALPHA
                && b < FULL_ALPHA
                && Math.abs(a - b) <= ALPHA_MERGE_TOLERANCE;
    }

    private static void appendSegment(
            final List<FadeSegment> target, final int start, final int end, final float alpha) {
        if (end <= start) {
            return;
        }
        if (!target.isEmpty()) {
            final int lastIndex = target.size() - 1;
            final FadeSegment previous = target.get(lastIndex);
            if (previous.endOffset() == start && canMergeAlpha(previous.alpha(), alpha)) {
                target.set(lastIndex, new FadeSegment(previous.startOffset(), end, previous.alpha()));
                return;
            }
        }
        target.add(new FadeSegment(start, end, alpha));
    }

    private static float charAlpha(final FadeSpan span, final int offset, final long nowNanos) {
        final long charStart = span.startNanos + (long) (offset - span.startOffset) * span.charDelayNanos;
        final long elapsed = nowNanos - charStart;
        if (elapsed <= 0L) {
            return ZERO_ALPHA;
        }
        if (span.durationNanos <= 0L || elapsed >= span.durationNanos) {
            return FULL_ALPHA;
        }
        final double raw = AcpMotion.clamp01((double) elapsed / (double) span.durationNanos);
        return (float) AcpMotion.clamp01(AcpMotion.EMPHASIZED.sample(raw));
    }

    private void pruneExpired(final long nowNanos) {
        for (int index = spans.size() - 1; index >= 0; index--) {
            final FadeSpan span = spans.get(index);
            final long lastCharIndex = Math.max(0, span.endOffset - span.startOffset - 1);
            final long endNanos = span.startNanos + lastCharIndex * span.charDelayNanos + span.durationNanos;
            if (nowNanos >= endNanos) {
                spans.remove(index);
            }
        }
    }

    private void trimOverlap(final int newStart, final int newEnd) {
        for (int index = spans.size() - 1; index >= 0; index--) {
            final FadeSpan existing = spans.get(index);
            if (existing.endOffset <= newStart || existing.startOffset >= newEnd) {
                continue;
            }
            spans.remove(index);
            if (existing.startOffset < newStart) {
                spans.add(
                        index,
                        new FadeSpan(
                                existing.startOffset,
                                newStart,
                                existing.startNanos,
                                existing.charDelayNanos,
                                existing.durationNanos));
            }
            if (existing.endOffset > newEnd) {
                final int insertAt = existing.startOffset < newStart ? index + 1 : index;
                final long shiftedStartNanos =
                        existing.startNanos + (long) (newEnd - existing.startOffset) * existing.charDelayNanos;
                spans.add(
                        insertAt,
                        new FadeSpan(
                                newEnd,
                                existing.endOffset,
                                shiftedStartNanos,
                                existing.charDelayNanos,
                                existing.durationNanos));
            }
        }
    }

    private void insertSorted(final FadeSpan candidate) {
        int index = spans.size();
        while (index > 0 && spans.get(index - 1).startOffset > candidate.startOffset) {
            index--;
        }
        spans.add(index, candidate);
    }

    private void recomputeBounds() {
        if (spans.isEmpty()) {
            minActiveOffset = Integer.MAX_VALUE;
            maxActiveOffset = Integer.MIN_VALUE;
            return;
        }
        minActiveOffset = spans.get(0).startOffset;
        maxActiveOffset = spans.get(spans.size() - 1).endOffset;
    }

    private record FadeSpan(int startOffset, int endOffset, long startNanos, long charDelayNanos, long durationNanos) {}

    record FadeSegment(int startOffset, int endOffset, float alpha) {}
}
