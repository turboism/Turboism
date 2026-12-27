package dev.turboism.plugin.atlasmaxrectsbssf.layout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class MaxRectsBssfTextureAtlasPlannerPropertyTest {

    @Test
    void successfulBoundedPlansAreCanonicalAndRespectGeometry() {
        final MaxRectsBssfTextureAtlasPlanner planner = new MaxRectsBssfTextureAtlasPlanner();
        final Random random = new Random(0x5441544cL);
        int successfulPlans = 0;

        for (int sample = 0; sample < 512; sample++) {
            final int pageWidth = 4 + random.nextInt(29);
            final int pageHeight = 4 + random.nextInt(29);
            final int maximumMargin = (Math.min(pageWidth, pageHeight) - 1) / 2;
            final int margin = random.nextInt(Math.min(maximumMargin, 3) + 1);
            final int padding = random.nextInt(3);
            final TextureAtlasLayoutConstraints constraints =
                    new TextureAtlasLayoutConstraints(pageWidth, pageHeight, margin, padding, 1, false, false);
            final List<TextureAtlasLayoutItem> items = randomItems(random, sample);

            try {
                final TextureAtlasLayoutPlan forward = planner.plan(items, constraints);
                final List<TextureAtlasLayoutItem> reversed = new ArrayList<>(items);
                Collections.reverse(reversed);
                assertEquals(forward, planner.plan(reversed, constraints));
                assertGeometry(forward, constraints);
                successfulPlans++;
            } catch (TextureAtlasPackingException expected) {
                org.junit.jupiter.api.Assertions.assertTrue(
                        expected.reason() == TextureAtlasPackingException.Reason.PAGE_BUDGET_EXHAUSTED
                                || expected.reason() == TextureAtlasPackingException.Reason.ITEM_DOES_NOT_FIT);
            }
        }

        assertTrue(successfulPlans > 100, "property sample should exercise many successful plans");
    }

    @Test
    void multiPagePlansMatchUnprunedReferenceAndReduceExpandedNodes() {
        final MaxRectsBssfTextureAtlasPlanner planner = new MaxRectsBssfTextureAtlasPlanner();
        final Random random = new Random(0x4d554c54L);
        int multiPageMatches = 0;
        int totalOptimizedNodes = 0;
        int totalReferenceNodes = 0;
        int totalPrunedBranches = 0;
        int totalMemoHits = 0;

        for (int sample = 0; sample < 160; sample++) {
            final int pageWidth = 10 + random.nextInt(11);
            final int pageHeight = 10 + random.nextInt(11);
            final int margin = random.nextInt(2);
            final int padding = random.nextInt(2);
            final int maxPages = 2 + random.nextInt(3); // 2..4 pages for tractable unpruned reference
            final TextureAtlasLayoutConstraints constraints =
                    new TextureAtlasLayoutConstraints(pageWidth, pageHeight, margin, padding, maxPages, false, false);

            final int count = 5 + random.nextInt(7);
            final List<TextureAtlasLayoutItem> items = new ArrayList<>(count);
            final int usableW = pageWidth - 2 * margin;
            final int usableH = pageHeight - 2 * margin;
            for (int index = 0; index < count; index++) {
                final int maxItemW = Math.max(1, usableW - padding);
                final int maxItemH = Math.max(1, usableH - padding);
                final int width = 1 + random.nextInt(maxItemW);
                final int height = 1 + random.nextInt(maxItemH);
                items.add(new TextureAtlasLayoutItem("mp-" + sample + "-" + index, width, height));
            }
            Collections.shuffle(items, random);

            final ReferenceRun reference = UnprunedReferencePlanner.plan(items, constraints);
            if (reference.plan() != null) {
                final MaxRectsBssfTextureAtlasPlanner.PlanWithMetrics optimized =
                        planner.planWithMetrics(items, constraints, false);
                assertTrue(
                        optimized.metrics().expandedNodes() < 64,
                        "sample " + sample + " exceeded post-feasible cutoff: " + optimized.metrics());
                assertEquals(
                        reference.plan().pageCount(),
                        optimized.plan().pageCount(),
                        "sample " + sample + " page count mismatch below post-feasible cutoff");
                assertEquals(
                        reference.plan().placements().stream()
                                .map(TextureAtlasPlacement::textureId)
                                .toList(),
                        optimized.plan().placements().stream()
                                .map(TextureAtlasPlacement::textureId)
                                .toList(),
                        "sample " + sample + " texture IDs mismatch");
                assertEquals(optimized.plan(), planner.plan(items, constraints, true), "parallel mismatch");

                final List<TextureAtlasLayoutItem> reversed = new ArrayList<>(items);
                Collections.reverse(reversed);
                assertEquals(optimized.plan(), planner.plan(reversed, constraints, false), "reversed mismatch");
                assertMultiPageGeometry(optimized.plan(), constraints);

                totalOptimizedNodes += optimized.metrics().expandedNodes();
                totalReferenceNodes += reference.expandedNodes();
                totalPrunedBranches += optimized.metrics().prunedBranches();
                totalMemoHits += optimized.metrics().memoExactHits()
                        + optimized.metrics().memoFailureHits();
                if (optimized.plan().pageCount() >= 2) {
                    multiPageMatches++;
                }
            } else {
                final TextureAtlasPackingException actual = org.junit.jupiter.api.Assertions.assertThrows(
                        TextureAtlasPackingException.class, () -> planner.plan(items, constraints, false));
                assertEquals(reference.failureReason(), actual.reason());
                assertEquals(reference.failureTextureId(), actual.textureId());
            }
        }

        assertTrue(multiPageMatches >= 40, "expected >= 40 multi-page matches, got " + multiPageMatches);
        assertTrue(totalPrunedBranches > 0, "expected branch-and-bound pruning across multi-page samples");
        assertTrue(
                totalOptimizedNodes < totalReferenceNodes,
                "expected optimized expanded nodes ("
                        + totalOptimizedNodes
                        + ") < unpruned reference nodes ("
                        + totalReferenceNodes
                        + ")");
        assertTrue(totalMemoHits > 0, "expected memoization hits across multi-page samples, got " + totalMemoHits);
    }

    private static void assertMultiPageGeometry(
            final TextureAtlasLayoutPlan plan, final TextureAtlasLayoutConstraints constraints) {
        assertTrue(plan.pageCount() >= 1 && plan.pageCount() <= constraints.maxPages());
        final List<TextureAtlasPlacement> placements = plan.placements();
        for (int index = 0; index < placements.size(); index++) {
            final TextureAtlasPlacement placement = placements.get(index);
            assertTrue(placement.pageIndex() >= 0 && placement.pageIndex() < plan.pageCount());
            assertTrue(placement.x() >= constraints.edgeMargin());
            assertTrue(placement.y() >= constraints.edgeMargin());
            assertTrue((long) placement.x() + placement.width() <= constraints.pageWidth() - constraints.edgeMargin());
            assertTrue(
                    (long) placement.y() + placement.height() <= constraints.pageHeight() - constraints.edgeMargin());
            for (int previous = 0; previous < index; previous++) {
                final TextureAtlasPlacement other = placements.get(previous);
                if (other.pageIndex() == placement.pageIndex()) {
                    assertSeparated(placement, other, constraints.itemPadding());
                }
            }
        }
    }

    private record ReferenceRun(
            TextureAtlasLayoutPlan plan,
            TextureAtlasPackingException.Reason failureReason,
            String failureTextureId,
            int expandedNodes) {}

    /** Baseline unpruned, depth-keyed reference implementation mirroring the pre-optimization search. */
    private static final class UnprunedReferencePlanner {
        private static final java.util.Comparator<TextureAtlasLayoutItem> ID_ORDER =
                java.util.Comparator.comparing(TextureAtlasLayoutItem::textureId);
        private static final List<java.util.Comparator<TextureAtlasLayoutItem>> CANDIDATE_ORDERS = List.of(
                java.util.Comparator.comparingLong((TextureAtlasLayoutItem item) -> (long) item.width() * item.height())
                        .reversed(),
                java.util.Comparator.comparingLong(
                                (TextureAtlasLayoutItem item) -> 2L * ((long) item.width() + item.height()))
                        .reversed(),
                java.util.Comparator.comparingLong(TextureAtlasLayoutItem::width)
                        .reversed(),
                java.util.Comparator.comparingLong(TextureAtlasLayoutItem::height)
                        .reversed(),
                java.util.Comparator.comparingLong(
                                (TextureAtlasLayoutItem item) -> Math.max(item.width(), item.height()))
                        .reversed());
        private static final java.util.Comparator<TextureAtlasPlacement> PLACEMENT_ORDER =
                java.util.Comparator.comparingInt(TextureAtlasPlacement::pageIndex)
                        .thenComparingInt(TextureAtlasPlacement::y)
                        .thenComparingInt(TextureAtlasPlacement::x)
                        .thenComparing(TextureAtlasPlacement::textureId);

        private static ReferenceRun plan(
                final List<TextureAtlasLayoutItem> items, final TextureAtlasLayoutConstraints constraints) {
            final List<TextureAtlasLayoutItem> inputs = new ArrayList<>(items);
            inputs.sort(ID_ORDER);
            final int[] nodes = new int[1];
            final SearchResult result = search(inputs, constraints, 0, new java.util.HashMap<>(), nodes);
            if (result == null) {
                return new ReferenceRun(
                        null,
                        TextureAtlasPackingException.Reason.PAGE_BUDGET_EXHAUSTED,
                        inputs.get(0).textureId(),
                        nodes[0]);
            }
            final List<TextureAtlasPlacement> placements = new ArrayList<>(result.placements());
            placements.sort(java.util.Comparator.comparing(TextureAtlasPlacement::textureId));
            return new ReferenceRun(
                    new TextureAtlasLayoutPlan(
                            constraints.pageWidth(), constraints.pageHeight(), result.pageCount(), placements),
                    null,
                    null,
                    nodes[0]);
        }

        private static SearchResult search(
                final List<TextureAtlasLayoutItem> remaining,
                final TextureAtlasLayoutConstraints constraints,
                final int pageIndex,
                final java.util.Map<SearchKey, SearchResult> memo,
                final int[] nodes) {
            if (remaining.isEmpty()) return new SearchResult(pageIndex, List.of());
            final int pagesLeft = constraints.maxPages() - pageIndex;
            if (pagesLeft < 1) return null;
            final SearchKey key = new SearchKey(
                    remaining.stream().map(TextureAtlasLayoutItem::textureId).toList(), pagesLeft);
            if (memo.containsKey(key)) return memo.get(key);

            nodes[0]++;
            SearchResult best = null;
            for (CandidatePlan page : pageCandidates(remaining, constraints, pageIndex)) {
                final java.util.Set<String> placedIds = page.plan().placements().stream()
                        .map(TextureAtlasPlacement::textureId)
                        .collect(java.util.stream.Collectors.toSet());
                final List<TextureAtlasLayoutItem> next = remaining.stream()
                        .filter(item -> !placedIds.contains(item.textureId()))
                        .toList();
                final SearchResult tail = search(next, constraints, pageIndex + 1, memo, nodes);
                if (tail == null) continue;
                final List<TextureAtlasPlacement> combined =
                        new ArrayList<>(page.plan().placements());
                combined.addAll(tail.placements());
                final SearchResult candidate = new SearchResult(tail.pageCount(), List.copyOf(combined));
                if (best == null || SearchResult.ORDER.compare(candidate, best) < 0) best = candidate;
            }
            memo.put(key, best);
            return best;
        }

        private static List<CandidatePlan> pageCandidates(
                final List<TextureAtlasLayoutItem> items,
                final TextureAtlasLayoutConstraints constraints,
                final int pageIndex) {
            final java.util.Map<List<String>, CandidatePlan> unique = new java.util.LinkedHashMap<>();
            for (int orderIndex = 0; orderIndex < CANDIDATE_ORDERS.size(); orderIndex++) {
                final List<TextureAtlasLayoutItem> ordered = new ArrayList<>(items);
                ordered.sort(CANDIDATE_ORDERS.get(orderIndex).thenComparing(ID_ORDER));
                final CandidatePlan candidate = tryCandidate(ordered, constraints, orderIndex, pageIndex);
                if (candidate.plan().placements().isEmpty()) continue;
                final List<String> ids = candidate.plan().placements().stream()
                        .map(TextureAtlasPlacement::textureId)
                        .sorted()
                        .toList();
                unique.merge(
                        ids, candidate, (left, right) -> CandidatePlan.ORDER.compare(left, right) <= 0 ? left : right);
            }
            final List<CandidatePlan> candidates = new ArrayList<>(unique.values());
            candidates.sort(CandidatePlan.ORDER);
            return candidates;
        }

        private static CandidatePlan tryCandidate(
                final List<TextureAtlasLayoutItem> ordered,
                final TextureAtlasLayoutConstraints constraints,
                final int orderIndex,
                final int pageIndex) {
            final int usableX = constraints.edgeMargin();
            final int usableY = constraints.edgeMargin();
            final int usableWidth = constraints.pageWidth() - 2 * constraints.edgeMargin();
            final int usableHeight = constraints.pageHeight() - 2 * constraints.edgeMargin();
            final List<Rect> freeRects = new ArrayList<>();
            freeRects.add(new Rect(usableX, usableY, usableWidth, usableHeight));
            final List<TextureAtlasPlacement> placements = new ArrayList<>();
            final int padding = constraints.itemPadding();

            for (TextureAtlasLayoutItem item : ordered) {
                final int rw = item.width() + padding;
                final int rh = item.height() + padding;
                Candidate best = null;
                for (Rect free : freeRects) {
                    if (rw > free.width() || rh > free.height()) continue;
                    final int ww = free.width() - rw;
                    final int hw = free.height() - rh;
                    final Candidate c = new Candidate(free.x(), free.y(), Math.min(ww, hw), Math.max(ww, hw));
                    if (best == null || Candidate.ORDER.compare(c, best) < 0) best = c;
                }
                if (best == null) continue;
                splitAndPrune(freeRects, new Rect(best.x(), best.y(), rw, rh));
                placements.add(new TextureAtlasPlacement(
                        item.textureId(), pageIndex, best.x(), best.y(), item.width(), item.height(), false));
            }
            placements.sort(java.util.Comparator.comparing(TextureAtlasPlacement::textureId));
            final TextureAtlasLayoutPlan plan = new TextureAtlasLayoutPlan(
                    constraints.pageWidth(), constraints.pageHeight(), pageIndex + 1, placements);
            java.math.BigInteger area = java.math.BigInteger.ZERO;
            for (Rect r : freeRects) {
                area = area.add(
                        java.math.BigInteger.valueOf(r.width()).multiply(java.math.BigInteger.valueOf(r.height())));
            }
            return new CandidatePlan(plan, area, orderIndex);
        }

        private static void splitAndPrune(final List<Rect> freeRects, final Rect used) {
            final List<Rect> splits = new ArrayList<>();
            for (Rect free : freeRects) {
                if (!free.intersects(used)) {
                    if (free.hasArea()) splits.add(free);
                    continue;
                }
                if (used.x() > free.x()) add(splits, free.x(), free.y(), used.x() - free.x(), free.height());
                if (used.right() < free.right())
                    add(splits, used.right(), free.y(), free.right() - used.right(), free.height());
                if (used.y() > free.y()) add(splits, free.x(), free.y(), free.width(), used.y() - free.y());
                if (used.bottom() < free.bottom())
                    add(splits, free.x(), used.bottom(), free.width(), free.bottom() - used.bottom());
            }
            freeRects.clear();
            for (int i = 0; i < splits.size(); i++) {
                boolean contained = false;
                for (int j = 0; j < splits.size(); j++) {
                    if (i != j && splits.get(j).contains(splits.get(i))) {
                        contained = true;
                        break;
                    }
                }
                if (!contained) freeRects.add(splits.get(i));
            }
        }

        private static void add(final List<Rect> target, final int x, final int y, final int w, final int h) {
            final Rect r = new Rect(x, y, w, h);
            if (r.hasArea()) target.add(r);
        }

        private record SearchKey(List<String> ids, int pagesLeft) {}

        private record Candidate(int x, int y, int shortSideWaste, int longSideWaste) {
            private static final java.util.Comparator<Candidate> ORDER = java.util.Comparator.comparingInt(
                            Candidate::shortSideWaste)
                    .thenComparingInt(Candidate::longSideWaste)
                    .thenComparingInt(Candidate::y)
                    .thenComparingInt(Candidate::x);
        }

        private record CandidatePlan(TextureAtlasLayoutPlan plan, java.math.BigInteger freeArea, int orderIndex) {
            private static final java.util.Comparator<CandidatePlan> ORDER = java.util.Comparator.comparingInt(
                            (CandidatePlan c) -> c.plan().placements().size())
                    .reversed()
                    .thenComparing(CandidatePlan::freeArea)
                    .thenComparing(CandidatePlan::plan, CandidatePlan::comparePlans)
                    .thenComparingInt(CandidatePlan::orderIndex);

            private static int comparePlans(final TextureAtlasLayoutPlan left, final TextureAtlasLayoutPlan right) {
                final List<TextureAtlasPlacement> l = new ArrayList<>(left.placements());
                final List<TextureAtlasPlacement> r = new ArrayList<>(right.placements());
                l.sort(PLACEMENT_ORDER);
                r.sort(PLACEMENT_ORDER);
                for (int i = 0; i < l.size(); i++) {
                    final int cmp = PLACEMENT_ORDER.compare(l.get(i), r.get(i));
                    if (cmp != 0) return cmp;
                }
                return 0;
            }
        }

        private record SearchResult(int pageCount, List<TextureAtlasPlacement> placements) {
            private static final java.util.Comparator<SearchResult> ORDER = java.util.Comparator.comparingInt(
                            SearchResult::pageCount)
                    .thenComparing(SearchResult::placements, SearchResult::comparePlacements);

            private static int comparePlacements(
                    final List<TextureAtlasPlacement> left, final List<TextureAtlasPlacement> right) {
                final List<TextureAtlasPlacement> l = new ArrayList<>(left);
                final List<TextureAtlasPlacement> r = new ArrayList<>(right);
                l.sort(PLACEMENT_ORDER);
                r.sort(PLACEMENT_ORDER);
                for (int i = 0; i < Math.min(l.size(), r.size()); i++) {
                    final int cmp = PLACEMENT_ORDER.compare(l.get(i), r.get(i));
                    if (cmp != 0) return cmp;
                }
                return Integer.compare(l.size(), r.size());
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

    private static List<TextureAtlasLayoutItem> randomItems(final Random random, final int sample) {
        final int count = 1 + random.nextInt(8);
        final List<TextureAtlasLayoutItem> items = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            items.add(new TextureAtlasLayoutItem(
                    "sample-" + sample + "-item-" + index, 1 + random.nextInt(12), 1 + random.nextInt(12)));
        }
        Collections.shuffle(items, random);
        return List.copyOf(items);
    }

    private static void assertGeometry(
            final TextureAtlasLayoutPlan plan, final TextureAtlasLayoutConstraints constraints) {
        final List<TextureAtlasPlacement> placements = plan.placements();
        for (int index = 0; index < placements.size(); index++) {
            final TextureAtlasPlacement placement = placements.get(index);
            assertTrue(placement.x() >= constraints.edgeMargin());
            assertTrue(placement.y() >= constraints.edgeMargin());
            assertTrue((long) placement.x() + placement.width() <= constraints.pageWidth() - constraints.edgeMargin());
            assertTrue(
                    (long) placement.y() + placement.height() <= constraints.pageHeight() - constraints.edgeMargin());
            for (int previous = 0; previous < index; previous++) {
                assertSeparated(placement, placements.get(previous), constraints.itemPadding());
            }
        }
    }

    private static void assertSeparated(
            final TextureAtlasPlacement left, final TextureAtlasPlacement right, final int padding) {
        assertTrue((long) left.x() + left.width() + padding <= right.x()
                || (long) right.x() + right.width() + padding <= left.x()
                || (long) left.y() + left.height() + padding <= right.y()
                || (long) right.y() + right.height() + padding <= left.y());
    }
}
