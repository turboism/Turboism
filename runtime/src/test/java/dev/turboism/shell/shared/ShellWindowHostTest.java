package dev.turboism.shell.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class ShellWindowHostTest {

    @Test
    void closeIsolatesRuntimeExceptionAndLinkageErrorAcrossSyncAndEdtHooks() throws Exception {
        final ShellWindowHost host = new ShellWindowHost();
        final List<String> executed = new CopyOnWriteArrayList<>();
        final CountDownLatch edtDone = new CountDownLatch(1);

        host.onCloseSync(() -> {
            executed.add("sync-1");
            throw new IllegalStateException("sync runtime failure");
        });
        host.onCloseSync(() -> {
            executed.add("sync-2");
            throw new NoClassDefFoundError("sync.MissingType");
        });
        host.onCloseSync(() -> executed.add("sync-3"));

        host.onCloseEdt(() -> {
            executed.add("edt-1");
            throw new IllegalStateException("edt runtime failure");
        });
        host.onCloseEdt(() -> {
            executed.add("edt-2");
            throw new NoClassDefFoundError("edt.MissingType");
        });
        host.onCloseEdt(() -> {
            executed.add("edt-3");
            edtDone.countDown();
        });

        host.close();
        assertTrue(edtDone.await(5, TimeUnit.SECONDS));
        assertEquals(List.of("sync-1", "sync-2", "sync-3", "edt-1", "edt-2", "edt-3"), executed);
    }

    @Test
    void closedHostIsolatesLateSyncAndEdtHooks() throws Exception {
        final ShellWindowHost host = new ShellWindowHost();
        host.close();

        final AtomicInteger lateSync = new AtomicInteger();
        host.onCloseSync(() -> {
            lateSync.incrementAndGet();
            throw new IllegalStateException("late sync failure");
        });
        host.onCloseSync(() -> {
            lateSync.incrementAndGet();
            throw new NoClassDefFoundError("late.SyncType");
        });
        assertEquals(2, lateSync.get());

        final CountDownLatch lateEdtRan = new CountDownLatch(2);
        host.onCloseEdt(() -> {
            lateEdtRan.countDown();
            throw new IllegalStateException("late edt failure");
        });
        host.onCloseEdt(lateEdtRan::countDown);
        assertTrue(lateEdtRan.await(5, TimeUnit.SECONDS));
    }

    @Test
    void closePropagatesVirtualMachineErrorAfterCompletingRemainingSyncAndEdtCleanup() throws Exception {
        final ShellWindowHost host = new ShellWindowHost();
        final AtomicInteger trailingSync = new AtomicInteger();
        final CountDownLatch edtRan = new CountDownLatch(1);

        host.onCloseSync(() -> {
            throw new OutOfMemoryError("synthetic sync oom");
        });
        host.onCloseSync(trailingSync::incrementAndGet);
        host.onCloseEdt(edtRan::countDown);

        assertThrows(OutOfMemoryError.class, host::close);
        assertEquals(1, trailingSync.get());
        assertTrue(edtRan.await(5, TimeUnit.SECONDS));
    }
}
