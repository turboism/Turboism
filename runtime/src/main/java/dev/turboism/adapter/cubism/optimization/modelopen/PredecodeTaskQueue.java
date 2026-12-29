package dev.turboism.adapter.cubism.optimization.modelopen;

import java.util.AbstractQueue;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Bounded priority queue that enforces {@code capacity} on offer while dequeuing lower-tier
 * render-critical tasks ahead of background model-image tasks, and supports purging queued tasks
 * belonging to closed load sessions.
 */
final class PredecodeTaskQueue extends AbstractQueue<Runnable> implements BlockingQueue<Runnable> {

    private static final int PRIORITY_QUEUE_INITIAL_CAPACITY = 64;

    private final int capacity;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notEmpty = this.lock.newCondition();
    private final Condition notFull = this.lock.newCondition();
    private final PriorityQueue<Runnable> heap;

    PredecodeTaskQueue(final int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive: " + capacity);
        }
        this.capacity = capacity;
        this.heap = new PriorityQueue<>(
                Math.min(capacity, PRIORITY_QUEUE_INITIAL_CAPACITY), PredecodeTaskQueue::compareTasks);
    }

    private static int compareTasks(final Runnable left, final Runnable right) {
        final boolean leftPrioritized = left instanceof PrioritizedPredecodeTask;
        final boolean rightPrioritized = right instanceof PrioritizedPredecodeTask;
        if (leftPrioritized && rightPrioritized) {
            return ((PrioritizedPredecodeTask) left).compareTo((PrioritizedPredecodeTask) right);
        }
        if (leftPrioritized) {
            return -1;
        }
        if (rightPrioritized) {
            return 1;
        }
        return 0;
    }

    @Override
    public boolean offer(final Runnable task) {
        Objects.requireNonNull(task, "task");
        this.lock.lock();
        try {
            if (this.heap.size() >= this.capacity) {
                return false;
            }
            this.heap.offer(task);
            this.notEmpty.signal();
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public void put(final Runnable task) throws InterruptedException {
        Objects.requireNonNull(task, "task");
        this.lock.lockInterruptibly();
        try {
            while (this.heap.size() >= this.capacity) {
                this.notFull.await();
            }
            this.heap.offer(task);
            this.notEmpty.signal();
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public boolean offer(final Runnable task, final long timeout, final TimeUnit unit) throws InterruptedException {
        Objects.requireNonNull(task, "task");
        long remainingNanos = unit.toNanos(timeout);
        this.lock.lockInterruptibly();
        try {
            while (this.heap.size() >= this.capacity) {
                if (remainingNanos <= 0L) {
                    return false;
                }
                remainingNanos = this.notFull.awaitNanos(remainingNanos);
            }
            this.heap.offer(task);
            this.notEmpty.signal();
            return true;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public Runnable take() throws InterruptedException {
        this.lock.lockInterruptibly();
        try {
            while (this.heap.isEmpty()) {
                this.notEmpty.await();
            }
            final Runnable next = this.heap.poll();
            this.notFull.signal();
            return next;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public Runnable poll() {
        this.lock.lock();
        try {
            final Runnable next = this.heap.poll();
            if (next != null) {
                this.notFull.signal();
            }
            return next;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public Runnable poll(final long timeout, final TimeUnit unit) throws InterruptedException {
        long remainingNanos = unit.toNanos(timeout);
        this.lock.lockInterruptibly();
        try {
            while (this.heap.isEmpty()) {
                if (remainingNanos <= 0L) {
                    return null;
                }
                remainingNanos = this.notEmpty.awaitNanos(remainingNanos);
            }
            final Runnable next = this.heap.poll();
            this.notFull.signal();
            return next;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public Runnable peek() {
        this.lock.lock();
        try {
            return this.heap.peek();
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public int size() {
        this.lock.lock();
        try {
            return this.heap.size();
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public int remainingCapacity() {
        this.lock.lock();
        try {
            return Math.max(0, this.capacity - this.heap.size());
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public boolean remove(final Object item) {
        this.lock.lock();
        try {
            final boolean removed = this.heap.remove(item);
            if (removed) {
                this.notFull.signal();
            }
            return removed;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public boolean contains(final Object item) {
        this.lock.lock();
        try {
            return this.heap.contains(item);
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public void clear() {
        this.lock.lock();
        try {
            this.heap.clear();
            this.notFull.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public int drainTo(final Collection<? super Runnable> target) {
        return drainTo(target, Integer.MAX_VALUE);
    }

    @Override
    public int drainTo(final Collection<? super Runnable> target, final int maxElements) {
        Objects.requireNonNull(target, "target");
        if (target == this) {
            throw new IllegalArgumentException("Cannot drain queue into itself");
        }
        if (maxElements <= 0) {
            return 0;
        }
        this.lock.lock();
        try {
            int moved = 0;
            while (moved < maxElements && !this.heap.isEmpty()) {
                target.add(this.heap.poll());
                moved++;
            }
            if (moved > 0) {
                this.notFull.signalAll();
            }
            return moved;
        } finally {
            this.lock.unlock();
        }
    }

    @Override
    public Iterator<Runnable> iterator() {
        this.lock.lock();
        try {
            return new ArrayList<>(this.heap).iterator();
        } finally {
            this.lock.unlock();
        }
    }

    int removeLoadSessionTasks(final long closedSessionId) {
        List<PrioritizedPredecodeTask> cancelled = null;
        this.lock.lock();
        try {
            if (this.heap.isEmpty()) {
                return 0;
            }
            final Iterator<Runnable> iterator = this.heap.iterator();
            while (iterator.hasNext()) {
                final Runnable item = iterator.next();
                if (item instanceof PrioritizedPredecodeTask task && task.belongsToClosedSession(closedSessionId)) {
                    iterator.remove();
                    if (cancelled == null) {
                        cancelled = new ArrayList<>();
                    }
                    cancelled.add(task);
                }
            }
            if (cancelled != null) {
                this.notFull.signalAll();
            }
        } finally {
            this.lock.unlock();
        }
        if (cancelled == null) {
            return 0;
        }
        for (final PrioritizedPredecodeTask task : cancelled) {
            task.cancel();
        }
        return cancelled.size();
    }

    static final class PrioritizedPredecodeTask implements Runnable, Comparable<PrioritizedPredecodeTask> {

        private final int tier;
        private final long sequence;
        private final long loadSessionId;
        private final Runnable delegate;
        private final Runnable onCancel;

        PrioritizedPredecodeTask(
                final int tier,
                final long sequence,
                final long loadSessionId,
                final Runnable delegate,
                final Runnable onCancel) {
            this.tier = tier;
            this.sequence = sequence;
            this.loadSessionId = loadSessionId;
            this.delegate = delegate;
            this.onCancel = onCancel;
        }

        private boolean belongsToClosedSession(final long closedSessionId) {
            if (this.loadSessionId <= ModelOpenFlowBridge.NO_LOAD_SESSION) {
                return false;
            }
            return this.loadSessionId == closedSessionId
                    || !ModelOpenFlowBridge.isLoadSessionActive(this.loadSessionId);
        }

        private void cancel() {
            if (this.onCancel != null) {
                this.onCancel.run();
            }
        }

        @Override
        public void run() {
            if (!ModelOpenFlowBridge.isLoadSessionActive(this.loadSessionId)) {
                cancel();
                return;
            }
            this.delegate.run();
        }

        @Override
        public int compareTo(final PrioritizedPredecodeTask other) {
            final int tierComparison = Integer.compare(this.tier, other.tier);
            if (tierComparison != 0) {
                return tierComparison;
            }
            return Long.compare(this.sequence, other.sequence);
        }
    }
}
