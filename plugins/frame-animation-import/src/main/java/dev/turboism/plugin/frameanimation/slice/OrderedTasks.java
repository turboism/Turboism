package dev.turboism.plugin.frameanimation.slice;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** A single producer consumes results in submission order, including failures. */
final class OrderedTasks<T> {
    private final ExecutorService workers;
    private final ArrayDeque<Future<T>> pending = new ArrayDeque<>();

    OrderedTasks(ExecutorService workers) {
        this.workers = workers;
    }

    void submit(Callable<T> task) {
        pending.addLast(workers.submit(task));
    }

    int size() {
        return pending.size();
    }

    T take() throws IOException {
        try {
            return pending.removeFirst().get();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        } catch (ExecutionException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof RuntimeException runtime) throw runtime;
            if (cause instanceof Error error) throw error;
            throw new IOException(cause);
        }
    }
}
