package dev.turboism.plugin.atlasmaxrectsbssf.layout;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Deterministic single-page MaxRects planner using Best Short Side Fit. */
public final class MaxRectsBssfTextureAtlasPlanner {

    private static final Comparator<TextureAtlasLayoutItem> ID_ORDER =
            Comparator.comparing(TextureAtlasLayoutItem::textureId);
    private static final List<Comparator<TextureAtlasLayoutItem>> CANDIDATE_ORDERS = List.of(
            descending(item -> (long) item.width() * item.height()),
            descending(item -> 2L * ((long) item.width() + item.height())),
            descending(TextureAtlasLayoutItem::width),
            descending(TextureAtlasLayoutItem::height),
            descending(item -> Math.max(item.width(), item.height())));
    private static final Comparator<TextureAtlasPlacement> PLACEMENT_ORDER = Comparator.comparingInt(
                    TextureAtlasPlacement::pageIndex)
            .thenComparingInt(TextureAtlasPlacement::y)
            .thenComparingInt(TextureAtlasPlacement::x)
            .thenComparing(TextureAtlasPlacement::textureId);

    /**
     * Plans a layout sequentially. Equivalent to {@link #plan(List, TextureAtlasLayoutConstraints,
     * boolean)} with {@code parallel} false.
     *
     * @param items textures to place; the list is copied, so the caller's list is not mutated
     * @param constraints page size, page budget, and item padding to respect
     * @return the resulting plan; a plan with no placements and one page when {@code items} is empty
     * @throws TextureAtlasPackingException if a texture cannot fit one page, the page budget is
     *     exhausted, or a texture plus padding overflows the supported integer geometry
     * @throws IllegalArgumentException if two items share a texture ID
     * @throws NullPointerException if either argument is null
     */
    public TextureAtlasLayoutPlan plan(
            final List<TextureAtlasLayoutItem> items, final TextureAtlasLayoutConstraints constraints) {
        return plan(items, constraints, false);
    }

    /**
     * Plans a layout with Best Short Side Fit over several candidate item orderings, keeping the
     * best result. The outcome is deterministic and independent of {@code parallel}: placements are
     * ordered by page, then y, then x, then texture ID.
     *
     * @param items textures to place; the list is copied, so the caller's list is not mutated
     * @param constraints page size, page budget, and item padding to respect
     * @param parallel whether candidate orderings may be evaluated concurrently; affects speed only
     * @return the resulting plan; a plan with no placements and one page when {@code items} is empty
     * @throws TextureAtlasPackingException if a texture cannot fit one page, the page budget is
     *     exhausted, or a texture plus padding overflows the supported integer geometry
     * @throws IllegalArgumentException if two items share a texture ID
     * @throws NullPointerException if either argument is null
     */
    public TextureAtlasLayoutPlan plan(
            final List<TextureAtlasLayoutItem> items,
            final TextureAtlasLayoutConstraints constraints,
            final boolean parallel) {
        return planWithMetrics(items, constraints, parallel).plan();
    }

    PlanWithMetrics planWithMetrics(
            final List<TextureAtlasLayoutItem> items,
            final TextureAtlasLayoutConstraints constraints,
            final boolean parallel) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(constraints, "constraints");

        final List<TextureAtlasLayoutItem> inputs = new ArrayList<>(List.copyOf(items));
        rejectDuplicateIds(inputs);
        final List<PreparedItem> prepared = new ArrayList<>(prepare(inputs, constraints.itemPadding()));
        if (prepared.isEmpty()) {
            return new PlanWithMetrics(
                    new TextureAtlasLayoutPlan(constraints.pageWidth(), constraints.pageHeight(), 1, List.of()),
                    SearchMetrics.EMPTY);
        }

        prepared.sort(Comparator.comparing(PreparedItem::item, ID_ORDER));
        final long usableWidth = (long) constraints.pageWidth() - 2L * constraints.edgeMargin();
        final long usableHeight = (long) constraints.pageHeight() - 2L * constraints.edgeMargin();
        for (PreparedItem item : prepared) {
            if (usableWidth <= 0
                    || usableHeight <= 0
                    || item.reservedWidth() > usableWidth
                    || item.reservedHeight() > usableHeight) {
                throw new TextureAtlasPackingException(
                        item.item().textureId(), TextureAtlasPackingException.Reason.ITEM_DOES_NOT_FIT);
            }
        }
        final long usableArea = usableWidth * usableHeight;
        final SearchMetricsCounter metrics = new SearchMetricsCounter();
        final SearchResult result = search(
                List.copyOf(prepared),
                constraints,
                usableArea,
                0,
                constraints.maxPages(),
                new HashMap<>(),
                parallel,
                metrics);
        if (result == null) {
            throw new TextureAtlasPackingException(
                    prepared.get(0).item().textureId(), TextureAtlasPackingException.Reason.PAGE_BUDGET_EXHAUSTED);
        }
        final List<TextureAtlasPlacement> placements = new ArrayList<>(result.placements());
        placements.sort(Comparator.comparing(TextureAtlasPlacement::textureId));
        return new PlanWithMetrics(
                new TextureAtlasLayoutPlan(
                        constraints.pageWidth(), constraints.pageHeight(), result.pageCount(), placements),
                metrics.snapshot());
    }

    private static SearchResult search(
            final List<PreparedItem> remaining,
            final TextureAtlasLayoutConstraints constraints,
            final long usableArea,
            final int pageIndex,
            final int pageBudget,
            final Map<SearchKey, MemoEntry> memo,
            final boolean parallel,
            final SearchMetricsCounter metrics) {
        if (remaining.isEmpty()) return new SearchResult(0, List.of());
        if (pageBudget < 1 || minPagesByArea(remaining, usableArea) > pageBudget) {
            metrics.prunedBranches++;
            return null;
        }
        final SearchKey key = new SearchKey(
                remaining.stream().map(item -> item.item().textureId()).toList());
        final MemoEntry cached = memo.get(key);
        if (cached != null) {
            if (cached.exact() != null) {
                metrics.memoExactHits++;
                if (cached.computedDepth() != pageIndex) {
                    metrics.crossDepthMemoHits++;
                }
                return cached.exact().pageCount() <= pageBudget ? cached.exact() : null;
            }
            if (pageBudget <= cached.maxFailedPagesLeft()) {
                metrics.memoFailureHits++;
                if (cached.computedDepth() != pageIndex) {
                    metrics.crossDepthMemoHits++;
                }
                return null;
            }
        }

        metrics.expandedNodes++;
        int localBudget = pageBudget;
        SearchResult best = null;
        for (CandidatePlan page : pageCandidates(remaining, constraints, parallel)) {
            final Set<String> placedIds = page.plan().placements().stream()
                    .map(TextureAtlasPlacement::textureId)
                    .collect(java.util.stream.Collectors.toSet());
            final List<PreparedItem> next = remaining.stream()
                    .filter(item -> !placedIds.contains(item.item().textureId()))
                    .toList();
            if (next.isEmpty()) {
                final SearchResult candidate = new SearchResult(1, page.plan().placements());
                if (best == null || SearchResult.ORDER.compare(candidate, best) < 0) {
                    best = candidate;
                    localBudget = Math.min(localBudget, best.pageCount());
                }
                continue;
            }
            final int tailBudget = localBudget - 1;
            if (tailBudget < 1 || minPagesByArea(next, usableArea) > tailBudget) {
                metrics.prunedBranches++;
                continue;
            }
            final SearchResult tail =
                    search(next, constraints, usableArea, pageIndex + 1, tailBudget, memo, parallel, metrics);
            if (tail == null) continue;
            final List<TextureAtlasPlacement> combined = new ArrayList<>(
                    page.plan().placements().size() + tail.placements().size());
            combined.addAll(page.plan().placements());
            for (TextureAtlasPlacement placement : tail.placements()) {
                combined.add(shiftPage(placement, 1));
            }
            final SearchResult candidate = new SearchResult(1 + tail.pageCount(), List.copyOf(combined));
            if (best == null || SearchResult.ORDER.compare(candidate, best) < 0) {
                best = candidate;
                localBudget = Math.min(localBudget, best.pageCount());
            }
        }
        if (best != null) {
            memo.put(key, MemoEntry.exact(best, pageIndex));
        } else {
            final int failedBudget = cached == null ? pageBudget : Math.max(cached.maxFailedPagesLeft(), pageBudget);
            memo.put(key, MemoEntry.failed(failedBudget, pageIndex));
        }
        return best;
    }

    private static int minPagesByArea(final List<PreparedItem> items, final long usableArea) {
        long fullPages = 0;
        long remainder = 0;
        for (PreparedItem item : items) {
            final long itemArea = (long) item.reservedWidth() * item.reservedHeight();
            fullPages += itemArea / usableArea;
            remainder += itemArea % usableArea;
            if (remainder >= usableArea) {
                fullPages++;
                remainder -= usableArea;
            }
        }
        if (remainder > 0) {
            fullPages++;
        }
        return fullPages > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) fullPages;
    }

    private static TextureAtlasPlacement shiftPage(final TextureAtlasPlacement placement, final int pageOffset) {
        return new TextureAtlasPlacement(
                placement.textureId(),
                placement.pageIndex() + pageOffset,
                placement.x(),
                placement.y(),
                placement.width(),
                placement.height(),
                placement.rotated());
    }

    private static List<CandidatePlan> pageCandidates(
            final List<PreparedItem> prepared,
            final TextureAtlasLayoutConstraints constraints,
            final boolean parallel) {
        final java.util.stream.IntStream orders = java.util.stream.IntStream.range(0, CANDIDATE_ORDERS.size());
        final List<CandidatePlan> computed = (parallel ? orders.parallel() : orders)
                .mapToObj(orderIndex -> candidateForOrder(prepared, constraints, orderIndex))
                .filter(candidate ->
                        candidate != null && !candidate.plan().placements().isEmpty())
                .toList();
        final Map<List<String>, CandidatePlan> unique = new LinkedHashMap<>();
        for (CandidatePlan candidate : computed) {
            final List<String> ids = candidate.plan().placements().stream()
                    .map(TextureAtlasPlacement::textureId)
                    .sorted()
                    .toList();
            unique.merge(ids, candidate, (left, right) -> CandidatePlan.ORDER.compare(left, right) <= 0 ? left : right);
        }
        final List<CandidatePlan> candidates = new ArrayList<>(unique.values());
        candidates.sort(CandidatePlan.ORDER);
        return candidates;
    }

    private static CandidatePlan candidateForOrder(
            final List<PreparedItem> prepared, final TextureAtlasLayoutConstraints constraints, final int orderIndex) {
        final Comparator<TextureAtlasLayoutItem> order =
                CANDIDATE_ORDERS.get(orderIndex).thenComparing(ID_ORDER);
        final List<PreparedItem> ordered = new ArrayList<>(prepared);
        ordered.sort(Comparator.comparing(PreparedItem::item, order));
        return tryCandidate(ordered, constraints, orderIndex);
    }

    private static List<PreparedItem> prepare(final List<TextureAtlasLayoutItem> items, final int padding) {
        final List<PreparedItem> prepared = new ArrayList<>();
        for (TextureAtlasLayoutItem item : items) {
            final long reservedWidth = (long) item.width() + padding;
            final long reservedHeight = (long) item.height() + padding;
            if (reservedWidth > Integer.MAX_VALUE || reservedHeight > Integer.MAX_VALUE) {
                throw new TextureAtlasPackingException(
                        item.textureId(), TextureAtlasPackingException.Reason.INVALID_RESERVED_SIZE);
            }
            prepared.add(new PreparedItem(item, (int) reservedWidth, (int) reservedHeight));
        }
        return List.copyOf(prepared);
    }

    private static CandidatePlan tryCandidate(
            final List<PreparedItem> ordered, final TextureAtlasLayoutConstraints constraints, final int orderIndex) {
        final int usableX = constraints.edgeMargin();
        final int usableY = constraints.edgeMargin();
        final int usableWidth = constraints.pageWidth() - 2 * constraints.edgeMargin();
        final int usableHeight = constraints.pageHeight() - 2 * constraints.edgeMargin();
        final List<Rect> freeRects = new ArrayList<>();
        freeRects.add(new Rect(usableX, usableY, usableWidth, usableHeight));
        final List<TextureAtlasPlacement> placements = new ArrayList<>();

        for (PreparedItem prepared : ordered) {
            final Candidate candidate = bestCandidate(freeRects, prepared.reservedWidth(), prepared.reservedHeight());
            if (candidate == null) {
                continue;
            }
            final Rect used =
                    new Rect(candidate.x(), candidate.y(), prepared.reservedWidth(), prepared.reservedHeight());
            splitAndPrune(freeRects, used);
            final TextureAtlasLayoutItem item = prepared.item();
            placements.add(new TextureAtlasPlacement(
                    item.textureId(), 0, candidate.x(), candidate.y(), item.width(), item.height(), false));
        }

        placements.sort(Comparator.comparing(TextureAtlasPlacement::textureId));
        final TextureAtlasLayoutPlan plan =
                new TextureAtlasLayoutPlan(constraints.pageWidth(), constraints.pageHeight(), 1, placements);
        return new CandidatePlan(plan, freeArea(freeRects), orderIndex);
    }

    private static BigInteger freeArea(final List<Rect> freeRects) {
        BigInteger area = BigInteger.ZERO;
        for (Rect freeRect : freeRects) {
            area = area.add(BigInteger.valueOf(freeRect.width()).multiply(BigInteger.valueOf(freeRect.height())));
        }
        return area;
    }

    private static void rejectDuplicateIds(final List<TextureAtlasLayoutItem> items) {
        final Set<String> ids = new HashSet<>();
        for (TextureAtlasLayoutItem item : items) {
            Objects.requireNonNull(item, "item");
            if (!ids.add(item.textureId())) {
                throw new IllegalArgumentException("Duplicate texture ID: " + item.textureId());
            }
        }
    }

    private static Candidate bestCandidate(final List<Rect> freeRects, final int width, final int height) {
        Candidate best = null;
        for (Rect free : freeRects) {
            if (width > free.width() || height > free.height()) {
                continue;
            }
            final int widthWaste = free.width() - width;
            final int heightWaste = free.height() - height;
            final Candidate candidate = new Candidate(
                    free.x(), free.y(), Math.min(widthWaste, heightWaste), Math.max(widthWaste, heightWaste));
            if (best == null || Candidate.ORDER.compare(candidate, best) < 0) {
                best = candidate;
            }
        }
        return best;
    }

    private static void splitAndPrune(final List<Rect> freeRects, final Rect used) {
        final List<Rect> newSplits = new ArrayList<>();
        int unchangedCount = 0;
        for (int index = 0; index < freeRects.size(); index++) {
            final Rect free = freeRects.get(index);
            if (!free.intersects(used)) {
                if (free.hasArea()) {
                    freeRects.set(unchangedCount++, free);
                }
                continue;
            }
            if (used.x() > free.x()) {
                addIfHasArea(newSplits, free.x(), free.y(), used.x() - free.x(), free.height());
            }
            if (used.right() < free.right()) {
                addIfHasArea(newSplits, used.right(), free.y(), free.right() - used.right(), free.height());
            }
            if (used.y() > free.y()) {
                addIfHasArea(newSplits, free.x(), free.y(), free.width(), used.y() - free.y());
            }
            if (used.bottom() < free.bottom()) {
                addIfHasArea(newSplits, free.x(), used.bottom(), free.width(), free.bottom() - used.bottom());
            }
        }
        freeRects.subList(unchangedCount, freeRects.size()).clear();

        // The unchanged prefix is already containment-free, and no newly split sub-rectangle
        // can contain an unchanged rectangle (otherwise its parent intersecting rectangle would
        // have contained it already). Filter new splits against the unchanged prefix first,
        // then prune containment among the surviving new splits and append them.
        int survivingCount = 0;
        for (int index = 0; index < newSplits.size(); index++) {
            final Rect candidate = newSplits.get(index);
            if (!isContainedByAny(freeRects, unchangedCount, candidate)) {
                newSplits.set(survivingCount++, candidate);
            }
        }
        if (survivingCount == 0) {
            return;
        }
        if (survivingCount == 1) {
            freeRects.add(newSplits.get(0));
            return;
        }
        final boolean[] discarded = new boolean[survivingCount];
        for (int left = 0; left < survivingCount; left++) {
            if (discarded[left]) {
                continue;
            }
            final Rect first = newSplits.get(left);
            for (int right = left + 1; right < survivingCount; right++) {
                if (discarded[right]) {
                    continue;
                }
                final Rect second = newSplits.get(right);
                if (first.contains(second)) {
                    discarded[right] = true;
                } else if (second.contains(first)) {
                    discarded[left] = true;
                    break;
                }
            }
            if (!discarded[left]) {
                freeRects.add(first);
            }
        }
    }

    private static void addIfHasArea(
            final List<Rect> target, final int x, final int y, final int width, final int height) {
        final Rect rect = new Rect(x, y, width, height);
        if (rect.hasArea()) {
            target.add(rect);
        }
    }

    private static boolean isContainedByAny(final List<Rect> rects, final int count, final Rect candidate) {
        for (int index = 0; index < count; index++) {
            if (rects.get(index).contains(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static Comparator<TextureAtlasLayoutItem> descending(
            final java.util.function.ToLongFunction<TextureAtlasLayoutItem> metric) {
        return Comparator.comparingLong(metric).reversed();
    }

    private record PreparedItem(TextureAtlasLayoutItem item, int reservedWidth, int reservedHeight) {}

    private record Candidate(int x, int y, int shortSideWaste, int longSideWaste) {
        private static final Comparator<Candidate> ORDER = Comparator.comparingInt(Candidate::shortSideWaste)
                .thenComparingInt(Candidate::longSideWaste)
                .thenComparingInt(Candidate::y)
                .thenComparingInt(Candidate::x);
    }

    private record CandidatePlan(TextureAtlasLayoutPlan plan, BigInteger freeArea, int orderIndex) {
        private static final Comparator<CandidatePlan> ORDER = Comparator.comparingInt((CandidatePlan candidate) ->
                        candidate.plan().placements().size())
                .reversed()
                .thenComparing(CandidatePlan::freeArea)
                .thenComparing(CandidatePlan::plan, CandidatePlan::comparePlans)
                .thenComparingInt(CandidatePlan::orderIndex);

        private static int comparePlans(final TextureAtlasLayoutPlan left, final TextureAtlasLayoutPlan right) {
            final List<TextureAtlasPlacement> leftPlacements = new ArrayList<>(left.placements());
            final List<TextureAtlasPlacement> rightPlacements = new ArrayList<>(right.placements());
            leftPlacements.sort(PLACEMENT_ORDER);
            rightPlacements.sort(PLACEMENT_ORDER);
            for (int index = 0; index < leftPlacements.size(); index++) {
                final int compared = PLACEMENT_ORDER.compare(leftPlacements.get(index), rightPlacements.get(index));
                if (compared != 0) {
                    return compared;
                }
            }
            return 0;
        }
    }

    record PlanWithMetrics(TextureAtlasLayoutPlan plan, SearchMetrics metrics) {}

    record SearchMetrics(
            int expandedNodes, int memoExactHits, int memoFailureHits, int crossDepthMemoHits, int prunedBranches) {
        private static final SearchMetrics EMPTY = new SearchMetrics(0, 0, 0, 0, 0);
    }

    private static final class SearchMetricsCounter {
        private int expandedNodes;
        private int memoExactHits;
        private int memoFailureHits;
        private int crossDepthMemoHits;
        private int prunedBranches;

        private SearchMetrics snapshot() {
            return new SearchMetrics(expandedNodes, memoExactHits, memoFailureHits, crossDepthMemoHits, prunedBranches);
        }
    }

    private record SearchKey(List<String> textureIds) {}

    private record MemoEntry(SearchResult exact, int maxFailedPagesLeft, int computedDepth) {
        private static MemoEntry exact(final SearchResult result, final int computedDepth) {
            return new MemoEntry(result, 0, computedDepth);
        }

        private static MemoEntry failed(final int maxFailedPagesLeft, final int computedDepth) {
            return new MemoEntry(null, maxFailedPagesLeft, computedDepth);
        }
    }

    private record SearchResult(int pageCount, List<TextureAtlasPlacement> placements) {
        private static final Comparator<SearchResult> ORDER = Comparator.comparingInt(SearchResult::pageCount)
                .thenComparing(SearchResult::placements, SearchResult::comparePlacements);

        private static int comparePlacements(
                final List<TextureAtlasPlacement> left, final List<TextureAtlasPlacement> right) {
            final List<TextureAtlasPlacement> sortedLeft = new ArrayList<>(left);
            final List<TextureAtlasPlacement> sortedRight = new ArrayList<>(right);
            sortedLeft.sort(PLACEMENT_ORDER);
            sortedRight.sort(PLACEMENT_ORDER);
            for (int index = 0; index < Math.min(sortedLeft.size(), sortedRight.size()); index++) {
                final int compared = PLACEMENT_ORDER.compare(sortedLeft.get(index), sortedRight.get(index));
                if (compared != 0) return compared;
            }
            return Integer.compare(sortedLeft.size(), sortedRight.size());
        }
    }

    private record Rect(int x, int y, int width, int height) {
        private int right() {
            return x + width;
        }

        private int bottom() {
            return y + height;
        }

        private boolean hasArea() {
            return width > 0 && height > 0;
        }

        private boolean intersects(final Rect other) {
            return x < other.right() && right() > other.x() && y < other.bottom() && bottom() > other.y();
        }

        private boolean contains(final Rect other) {
            return other.x() >= x && other.y() >= y && other.right() <= right() && other.bottom() <= bottom();
        }
    }
}
