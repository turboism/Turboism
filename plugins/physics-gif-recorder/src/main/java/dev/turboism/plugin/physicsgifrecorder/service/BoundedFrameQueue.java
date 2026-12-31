package dev.turboism.plugin.physicsgifrecorder.service;

import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import java.util.ArrayDeque;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Strictly event/condition-driven bounded queue enforcing both frame-count and total-byte ceilings
 * between the capture thread and the background encoder thread.
 */
final class BoundedFrameQueue {
    private final ArrayDeque<PreviewRawFrame> frames = new ArrayDeque<>();
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition notFull = lock.newCondition();
    private final Condition notEmpty = lock.newCondition();
    private final int maxFrames;
    private final long maxBytes;
    private long queuedBytes;
    private boolean finished;
    private boolean aborted;

    BoundedFrameQueue(final int maxFrames, final long maxBytes) {
        this.maxFrames = maxFrames;
        this.maxBytes = maxBytes;
    }

    boolean put(final PreviewRawFrame frame) throws InterruptedException {
        final long frameBytes = frameByteSize(frame);
        lock.lock();
        try {
            while (!aborted
                    && !finished
                    && (frames.size() >= maxFrames || (!frames.isEmpty() && queuedBytes + frameBytes > maxBytes))) {
                notFull.await();
            }
            if (aborted || finished) {
                return false;
            }
            frames.addLast(frame);
            queuedBytes += frameBytes;
            notEmpty.signal();
            return true;
        } finally {
            lock.unlock();
        }
    }

    PreviewRawFrame take() throws InterruptedException {
        lock.lock();
        try {
            while (frames.isEmpty() && !finished && !aborted) {
                notEmpty.await();
            }
            if (aborted) {
                return null;
            }
            if (frames.isEmpty()) {
                return null;
            }
            final PreviewRawFrame next = frames.removeFirst();
            queuedBytes -= frameByteSize(next);
            notFull.signalAll();
            return next;
        } finally {
            lock.unlock();
        }
    }

    void finish() {
        lock.lock();
        try {
            finished = true;
            notEmpty.signalAll();
            notFull.signalAll();
        } finally {
            lock.unlock();
        }
    }

    void abort() {
        lock.lock();
        try {
            aborted = true;
            frames.clear();
            queuedBytes = 0L;
            notEmpty.signalAll();
            notFull.signalAll();
        } finally {
            lock.unlock();
        }
    }

    private static long frameByteSize(final PreviewRawFrame frame) {
        return (long) frame.width() * (long) frame.height() * frame.format().bytesPerPixel();
    }
}
