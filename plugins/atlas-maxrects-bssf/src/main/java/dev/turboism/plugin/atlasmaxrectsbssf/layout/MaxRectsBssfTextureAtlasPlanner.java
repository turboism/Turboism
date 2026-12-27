package dev.turboism.plugin.atlasmaxrectsbssf.layout;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic MaxRects planner using Best Short Side Fit (BSSF).
 *
 * <p>Multi-page planning searches across a fixed set of deterministic candidate item orderings
 * using branch-and-bound with an area lower bound, cross-depth memoization, and a deterministic
 * post-feasible node expansion cutoff ({@code 64} expanded nodes).
 *
 * <p><strong>Feasibility vs. page-count optimality:</strong> The node expansion cutoff is inactive
 * until at least one feasible layout within {@link TextureAtlasLayoutConstraints#maxPages()} has
 * been found, so exact page-budget feasibility is preserved (the planner will not report a false
 * {@link TextureAtlasPackingException.Reason#PAGE_BUDGET_EXHAUSTED} failure when a feasible layout
 * exists in the candidate search space). Once a feasible layout is found, reaching the
 * post-feasible cutoff stops further exploration deterministically (without memoizing truncated
 * subproblems). Consequently, searches that stay within the cutoff (or match the area lower bound)
 * achieve the minimum page count over the candidate orderings, whereas larger multi-page searches
 * that reach the post-feasible cutoff trade strict global page-count optimality for bounded runtime
 * while remaining deterministic and respecting the configured page budget.
 */
public final class MaxRectsBssfTextureAtlasPlanner {

    private static final int MAX_EXPANDED_NODES_AFTER_FEASIBLE = 64;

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
     * best feasible layout found (subject to the post-feasible multi-page search cutoff documented
     * on this class). The outcome is deterministic and independent of {@code parallel}: placements
     * are ordered by page, then y, then x, then texture ID.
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
        if (inputs.isEmpty()) {
            return new PlanWithMetrics(
                    new TextureAtlasLayoutPlan(constraints.pageWidth(), constraints.pageHeight(), 1, List.of()),
                    SearchMetrics.EMPTY);
        }

        inputs.sort(ID_ORDER);
        final List<PreparedItem> prepared = prepare(inputs, constraints.itemPadding());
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
        final int wordCount = ItemMask.wordCount(prepared.size());
        final ItemMask rootMask = ItemMask.all(prepared.size());
        final SearchMetricsCounter metrics = new SearchMetricsCounter();
        final SearchResult result = search(
                prepared,
                rootMask,
                wordCount,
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
            final ItemMask remainingMask,
            final int wordCount,
            final TextureAtlasLayoutConstraints constraints,
            final long usableArea,
            final int pageIndex,
            final int pageBudget,
            final Map<ItemMask, MemoEntry> memo,
            final boolean parallel,
            final SearchMetricsCounter metrics) {
        if (remaining.isEmpty()) {
            return new SearchResult(0, List.of());
        }
        final int minPages = minPagesByArea(remaining, usableArea);
        if (pageBudget < 1 || minPages > pageBudget) {
            metrics.prunedBranches++;
            return null;
        }
        final MemoEntry cached = memo.get(remainingMask);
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
        if (metrics.isNodeCapReached()) {
            metrics.nodeCapTruncated = true;
            metrics.prunedBranches++;
            return null;
        }

        metrics.expandedNodes++;
        int localBudget = pageBudget;
        SearchResult best = null;
        final List<CandidatePlan> candidates = pageCandidates(remaining, wordCount, constraints, parallel);
        for (int candidateIndex = 0; candidateIndex < candidates.size(); candidateIndex++) {
            if (metrics.nodeCapTruncated) {
                metrics.prunedBranches += candidates.size() - candidateIndex;
                break;
            }
            final CandidatePlan page = candidates.get(candidateIndex);
            final ItemMask placedMask = page.placedMask();
            final int nextCount = remaining.size() - page.plan().placements().size();
            if (nextCount == 0) {
                final SearchResult candidate = new SearchResult(1, page.plan().placements());
                if (best == null || candidate.pageCount() < best.pageCount()) {
                    best = candidate;
                    metrics.feasibleFound = true;
                    localBudget = Math.min(localBudget, best.pageCount() - 1);
                    if (best.pageCount() <= minPages || localBudget < minPages) {
                        metrics.prunedBranches += candidates.size() - candidateIndex - 1;
                        break;
                    }
                }
                continue;
            }
            final int tailBudget = localBudget - 1;
            if (tailBudget < 1) {
                metrics.prunedBranches++;
                continue;
            }
            final List<PreparedItem> next = new ArrayList<>(nextCount);
            for (int index = 0; index < remaining.size(); index++) {
                final PreparedItem item = remaining.get(index);
                if (!placedMask.get(item.index())) {
                    next.add(item);
                }
            }
            if (minPagesByArea(next, usableArea) > tailBudget) {
                metrics.prunedBranches++;
                continue;
            }
            final ItemMask nextMask = remainingMask.andNot(placedMask);
            final SearchResult tail = search(
                    next,
                    nextMask,
                    wordCount,
                    constraints,
                    usableArea,
                    pageIndex + 1,
                    tailBudget,
                    memo,
                    parallel,
                    metrics);
            if (tail == null) {
                continue;
            }
            final List<TextureAtlasPlacement> pagePlacements = page.plan().placements();
            final List<TextureAtlasPlacement> tailPlacements = tail.placements();
            final List<TextureAtlasPlacement> combined = new ArrayList<>(pagePlacements.size() + tailPlacements.size());
            combined.addAll(pagePlacements);
            for (int index = 0; index < tailPlacements.size(); index++) {
                combined.add(shiftPage(tailPlacements.get(index), 1));
            }
            final SearchResult candidate = new SearchResult(1 + tail.pageCount(), List.copyOf(combined));
            if (best == null || candidate.pageCount() < best.pageCount()) {
                best = candidate;
                metrics.feasibleFound = true;
                localBudget = Math.min(localBudget, best.pageCount() - 1);
                if (best.pageCount() <= minPages || localBudget < minPages) {
                    metrics.prunedBranches += candidates.size() - candidateIndex - 1;
                    break;
                }
            }
        }
        if (!metrics.nodeCapTruncated) {
            if (best != null) {
                memo.put(remainingMask, MemoEntry.exact(best, pageIndex));
            } else {
                final int failedBudget =
                        cached == null ? pageBudget : Math.max(cached.maxFailedPagesLeft(), pageBudget);
                memo.put(remainingMask, MemoEntry.failed(failedBudget, pageIndex));
            }
        }
        return best;
    }

    private static int minPagesByArea(final List<PreparedItem> items, final long usableArea) {
        long fullPages = 0;
        long remainder = 0;
        for (int index = 0; index < items.size(); index++) {
            final long itemArea = items.get(index).reservedArea();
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
            final int wordCount,
            final TextureAtlasLayoutConstraints constraints,
            final boolean parallel) {
        final java.util.stream.IntStream orders = java.util.stream.IntStream.range(0, CANDIDATE_ORDERS.size());
        final List<CandidatePlan> computed = (parallel ? orders.parallel() : orders)
                .mapToObj(orderIndex -> candidateForOrder(prepared, wordCount, constraints, orderIndex))
                .filter(candidate ->
                        candidate != null && !candidate.plan().placements().isEmpty())
                .toList();
        final Map<ItemMask, CandidatePlan> unique = new LinkedHashMap<>();
        for (int index = 0; index < computed.size(); index++) {
            final CandidatePlan candidate = computed.get(index);
            unique.merge(
                    candidate.placedMask(),
                    candidate,
                    (left, right) -> CandidatePlan.ORDER.compare(left, right) <= 0 ? left : right);
        }
        final List<CandidatePlan> candidates = new ArrayList<>(unique.values());
        candidates.sort(CandidatePlan.ORDER);
        return candidates;
    }

    private static CandidatePlan candidateForOrder(
            final List<PreparedItem> prepared,
            final int wordCount,
            final TextureAtlasLayoutConstraints constraints,
            final int orderIndex) {
        final Comparator<TextureAtlasLayoutItem> order =
                CANDIDATE_ORDERS.get(orderIndex).thenComparing(ID_ORDER);
        final List<PreparedItem> ordered = new ArrayList<>(prepared);
        ordered.sort(Comparator.comparing(PreparedItem::item, order));
        return tryCandidate(ordered, wordCount, constraints, orderIndex);
    }

    private static List<PreparedItem> prepare(final List<TextureAtlasLayoutItem> items, final int padding) {
        final List<PreparedItem> prepared = new ArrayList<>(items.size());
        for (int index = 0; index < items.size(); index++) {
            final TextureAtlasLayoutItem item = items.get(index);
            final long reservedWidth = (long) item.width() + padding;
            final long reservedHeight = (long) item.height() + padding;
            if (reservedWidth > Integer.MAX_VALUE || reservedHeight > Integer.MAX_VALUE) {
                throw new TextureAtlasPackingException(
                        item.textureId(), TextureAtlasPackingException.Reason.INVALID_RESERVED_SIZE);
            }
            prepared.add(new PreparedItem(
                    index, item, (int) reservedWidth, (int) reservedHeight, reservedWidth * reservedHeight));
        }
        return List.copyOf(prepared);
    }

    private static CandidatePlan tryCandidate(
            final List<PreparedItem> ordered,
            final int wordCount,
            final TextureAtlasLayoutConstraints constraints,
            final int orderIndex) {
        final int usableX = constraints.edgeMargin();
        final int usableY = constraints.edgeMargin();
        final int usableWidth = constraints.pageWidth() - 2 * constraints.edgeMargin();
        final int usableHeight = constraints.pageHeight() - 2 * constraints.edgeMargin();
        final List<Rect> freeRects = new ArrayList<>();
        freeRects.add(
                new Rect(usableX, usableY, usableWidth, usableHeight, usableX + usableWidth, usableY + usableHeight));
        final List<TextureAtlasPlacement> placements = new ArrayList<>();
        final long[] placedWords = new long[wordCount];
        final SplitScratch scratch = new SplitScratch();

        for (int index = 0; index < ordered.size(); index++) {
            final PreparedItem prepared = ordered.get(index);
            final int reservedWidth = prepared.reservedWidth();
            final int reservedHeight = prepared.reservedHeight();
            int bestX = -1;
            int bestY = -1;
            int bestShort = Integer.MAX_VALUE;
            int bestLong = Integer.MAX_VALUE;
            for (int freeIndex = 0, freeSize = freeRects.size(); freeIndex < freeSize; freeIndex++) {
                final Rect free = freeRects.get(freeIndex);
                if (reservedWidth > free.width || reservedHeight > free.height) {
                    continue;
                }
                final int widthWaste = free.width - reservedWidth;
                final int heightWaste = free.height - reservedHeight;
                final int shortWaste;
                final int longWaste;
                if (widthWaste <= heightWaste) {
                    shortWaste = widthWaste;
                    longWaste = heightWaste;
                } else {
                    shortWaste = heightWaste;
                    longWaste = widthWaste;
                }
                if (shortWaste < bestShort
                        || (shortWaste == bestShort
                                && (longWaste < bestLong
                                        || (longWaste == bestLong
                                                && (free.y < bestY || (free.y == bestY && free.x < bestX)))))) {
                    bestX = free.x;
                    bestY = free.y;
                    bestShort = shortWaste;
                    bestLong = longWaste;
                }
            }
            if (bestX < 0) {
                continue;
            }
            splitAndPrune(freeRects, bestX, bestY, bestX + reservedWidth, bestY + reservedHeight, scratch);
            final TextureAtlasLayoutItem item = prepared.item();
            placements.add(
                    new TextureAtlasPlacement(item.textureId(), 0, bestX, bestY, item.width(), item.height(), false));
            final int itemIndex = prepared.index();
            placedWords[itemIndex >>> 6] |= 1L << itemIndex;
        }

        placements.sort(Comparator.comparing(TextureAtlasPlacement::textureId));
        final TextureAtlasLayoutPlan plan =
                new TextureAtlasLayoutPlan(constraints.pageWidth(), constraints.pageHeight(), 1, placements);
        long freeAreaHi = 0L;
        long freeAreaLo = 0L;
        for (int index = 0, size = freeRects.size(); index < size; index++) {
            final Rect freeRect = freeRects.get(index);
            final long rectArea = (long) freeRect.width * freeRect.height;
            final long nextLo = freeAreaLo + rectArea;
            if (Long.compareUnsigned(nextLo, freeAreaLo) < 0) {
                freeAreaHi++;
            }
            freeAreaLo = nextLo;
        }
        return new CandidatePlan(plan, new ItemMask(placedWords), freeAreaHi, freeAreaLo, orderIndex);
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

    private static void splitAndPrune(
            final List<Rect> freeRects,
            final int usedX,
            final int usedY,
            final int usedRight,
            final int usedBottom,
            final SplitScratch scratch) {
        scratch.clear();
        int unchangedCount = 0;
        for (int index = 0, size = freeRects.size(); index < size; index++) {
            final Rect free = freeRects.get(index);
            if (free.x >= usedRight || free.right <= usedX || free.y >= usedBottom || free.bottom <= usedY) {
                freeRects.set(unchangedCount++, free);
                if (free.y < usedBottom && free.bottom > usedY) {
                    if (free.right == usedX) {
                        scratch.leftCover.add(free);
                    } else if (free.x == usedRight) {
                        scratch.rightCover.add(free);
                    }
                } else if (free.x < usedRight && free.right > usedX) {
                    if (free.bottom == usedY) {
                        scratch.topCover.add(free);
                    } else if (free.y == usedBottom) {
                        scratch.bottomCover.add(free);
                    }
                }
                continue;
            }
            if (usedX > free.x) {
                scratch.leftSplits.add(new Rect(free.x, free.y, usedX - free.x, free.height, usedX, free.bottom));
            }
            if (usedRight < free.right) {
                scratch.rightSplits.add(
                        new Rect(usedRight, free.y, free.right - usedRight, free.height, free.right, free.bottom));
            }
            if (usedY > free.y) {
                scratch.topSplits.add(new Rect(free.x, free.y, free.width, usedY - free.y, free.right, usedY));
            }
            if (usedBottom < free.bottom) {
                scratch.bottomSplits.add(
                        new Rect(free.x, usedBottom, free.width, free.bottom - usedBottom, free.right, free.bottom));
            }
        }
        freeRects.subList(unchangedCount, freeRects.size()).clear();

        // Each directional split group strictly crosses the opposite boundary of `used`, so groups
        // are pairwise mutually non-containing. An unchanged rectangle can only contain a split if
        // its corresponding edge coincides with `used`. Prune each group independently.
        appendPrunedGroup(freeRects, scratch.leftSplits, scratch.leftCover);
        appendPrunedGroup(freeRects, scratch.rightSplits, scratch.rightCover);
        appendPrunedGroup(freeRects, scratch.topSplits, scratch.topCover);
        appendPrunedGroup(freeRects, scratch.bottomSplits, scratch.bottomCover);
    }

    private static void appendPrunedGroup(final List<Rect> freeRects, final List<Rect> splits, final List<Rect> cover) {
        int survivingCount = splits.size();
        if (survivingCount == 0) {
            return;
        }
        if (!cover.isEmpty()) {
            int kept = 0;
            for (int index = 0; index < survivingCount; index++) {
                final Rect candidate = splits.get(index);
                if (!isContainedByAny(cover, candidate)) {
                    splits.set(kept++, candidate);
                }
            }
            survivingCount = kept;
            if (survivingCount == 0) {
                return;
            }
        }
        if (survivingCount == 1) {
            freeRects.add(splits.get(0));
            return;
        }
        for (int left = 0; left < survivingCount; left++) {
            final Rect first = splits.get(left);
            if (first == null) {
                continue;
            }
            boolean discarded = false;
            for (int right = left + 1; right < survivingCount; right++) {
                final Rect second = splits.get(right);
                if (second == null) {
                    continue;
                }
                if (first.contains(second)) {
                    splits.set(right, null);
                } else if (second.contains(first)) {
                    discarded = true;
                    break;
                }
            }
            if (!discarded) {
                freeRects.add(first);
            }
        }
    }

    private static boolean isContainedByAny(final List<Rect> rects, final Rect candidate) {
        for (int index = 0, size = rects.size(); index < size; index++) {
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

    private record PreparedItem(
            int index, TextureAtlasLayoutItem item, int reservedWidth, int reservedHeight, long reservedArea) {}

    private record CandidatePlan(
            TextureAtlasLayoutPlan plan, ItemMask placedMask, long freeAreaHi, long freeAreaLo, int orderIndex) {
        private static final Comparator<CandidatePlan> ORDER = Comparator.comparingInt((CandidatePlan candidate) ->
                        candidate.plan().placements().size())
                .reversed()
                .thenComparing(CandidatePlan::compareFreeArea)
                .thenComparing(CandidatePlan::plan, CandidatePlan::comparePlans)
                .thenComparingInt(CandidatePlan::orderIndex);

        private static int compareFreeArea(final CandidatePlan left, final CandidatePlan right) {
            final int highCompare = Long.compareUnsigned(left.freeAreaHi, right.freeAreaHi);
            return highCompare != 0 ? highCompare : Long.compareUnsigned(left.freeAreaLo, right.freeAreaLo);
        }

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
        private boolean feasibleFound;
        private boolean nodeCapTruncated;

        private boolean isNodeCapReached() {
            return feasibleFound && expandedNodes >= MAX_EXPANDED_NODES_AFTER_FEASIBLE;
        }

        private SearchMetrics snapshot() {
            return new SearchMetrics(expandedNodes, memoExactHits, memoFailureHits, crossDepthMemoHits, prunedBranches);
        }
    }

    private static final class ItemMask {
        private final long[] words;
        private final int hash;

        private ItemMask(final long[] words) {
            this.words = words;
            this.hash = Arrays.hashCode(words);
        }

        private static int wordCount(final int itemCount) {
            return (itemCount + 63) >>> 6;
        }

        private static ItemMask all(final int itemCount) {
            final int wordCount = wordCount(itemCount);
            final long[] words = new long[wordCount];
            final int fullWords = itemCount >>> 6;
            Arrays.fill(words, 0, fullWords, -1L);
            final int remainder = itemCount & 63;
            if (remainder != 0) {
                words[fullWords] = (1L << remainder) - 1L;
            }
            return new ItemMask(words);
        }

        private boolean get(final int index) {
            return (words[index >>> 6] & (1L << index)) != 0L;
        }

        private ItemMask andNot(final ItemMask placed) {
            final long[] next = new long[words.length];
            for (int index = 0; index < words.length; index++) {
                next[index] = words[index] & ~placed.words[index];
            }
            return new ItemMask(next);
        }

        @Override
        public boolean equals(final Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof ItemMask other)) {
                return false;
            }
            return this.hash == other.hash && Arrays.equals(this.words, other.words);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    private record MemoEntry(SearchResult exact, int maxFailedPagesLeft, int computedDepth) {
        private static MemoEntry exact(final SearchResult result, final int computedDepth) {
            return new MemoEntry(result, 0, computedDepth);
        }

        private static MemoEntry failed(final int maxFailedPagesLeft, final int computedDepth) {
            return new MemoEntry(null, maxFailedPagesLeft, computedDepth);
        }
    }

    private record SearchResult(int pageCount, List<TextureAtlasPlacement> placements) {}

    private static final class SplitScratch {
        private final List<Rect> leftSplits = new ArrayList<>();
        private final List<Rect> rightSplits = new ArrayList<>();
        private final List<Rect> topSplits = new ArrayList<>();
        private final List<Rect> bottomSplits = new ArrayList<>();
        private final List<Rect> leftCover = new ArrayList<>();
        private final List<Rect> rightCover = new ArrayList<>();
        private final List<Rect> topCover = new ArrayList<>();
        private final List<Rect> bottomCover = new ArrayList<>();

        private void clear() {
            leftSplits.clear();
            rightSplits.clear();
            topSplits.clear();
            bottomSplits.clear();
            leftCover.clear();
            rightCover.clear();
            topCover.clear();
            bottomCover.clear();
        }
    }

    private static final class Rect {
        private final int x;
        private final int y;
        private final int width;
        private final int height;
        private final int right;
        private final int bottom;

        private Rect(final int x, final int y, final int width, final int height, final int right, final int bottom) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
            this.right = right;
            this.bottom = bottom;
        }

        private boolean contains(final Rect other) {
            return other.x >= x && other.y >= y && other.right <= right && other.bottom <= bottom;
        }
    }
}
