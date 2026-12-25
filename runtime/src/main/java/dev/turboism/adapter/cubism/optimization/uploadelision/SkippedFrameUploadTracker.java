package dev.turboism.adapter.cubism.optimization.uploadelision;

import dev.turboism.core.runtime.work.FatalErrors;
import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.DoubleBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.nio.LongBuffer;
import java.nio.ShortBuffer;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Pure decision core for the skipped-frame upload elision experiment, kept free
 * of host-class references so its semantics are unit-testable. The bridge
 * extracts {@code (gl, bufferName, byteSize, buffer, position, limit, kind)}
 * and the frame-skipped/armed flags and delegates here.
 *
 * <p>An upload may be suppressed only while {@code skipped && armed} and a
 * recorded baseline exists for the same {@code (gl, name)}. In
 * {@link Compare#IDENTITY} mode the buffer object identity, byte size and
 * position/limit must match the baseline — no payload bytes are compared.
 * In {@link Compare#CONTENT} mode a matching meta signature is additionally
 * verified by raw-bit comparison against a private snapshot of the last
 * confirmed payload; different buffer objects carrying identical bytes elide
 * the same way, and a same-object in-place refill still passes. Snapshots cost
 * memory: {@code snapshotBytes} reports the live retained payload bytes,
 * {@code snapshotBytesPeak} the high-water mark, and
 * {@code compares}/{@code compareNanos} the comparison work.</p>
 *
 * <p>Each consult records only candidate content. Native return stages it, and
 * an existing real error check must confirm it before reuse. No check means no reuse. Context changes, buffer lifecycle
 * events, non-skipped frames and observer failures clear the whole table.
 * Entries live in an open-addressed table that grows from
 * {@link #INITIAL_SLOTS} up to {@link #MAX_SLOTS} on probe exhaustion and
 * rehashes on growth; {@code failedInserts} counts the rare cases where even
 * the capped table had no free slot (undercount, never overcount).</p>
 */
final class SkippedFrameUploadTracker {

    private static final int INITIAL_SLOTS = 512;
    private static final int MAX_SLOTS = 16_384;
    private static final int PROBES = 8;
    private static final int COMPARE_CHUNK_FLOATS = 256;
    private static final int COMPARE_CHUNK_DOUBLES = 128;
    /** Default retained-payload ceiling; configurable via the bridge. */
    static final long DEFAULT_SNAPSHOT_BUDGET = 64L * 1024 * 1024;

    /** Wrapper kind for per-side accounting. */
    enum Kind {
        FLOAT,
        INDEX
    }

    /** Baseline matching strategy, selected once at install time. */
    enum Compare {
        /** Object identity + size + region only; no payload reads. */
        IDENTITY,
        /** Meta signature plus raw-bit comparison against a snapshot. */
        CONTENT
    }

    /** Pass provenance, counted per call for the reason breakdown. */
    enum PassReason {
        /** Frame not skipped or the leg gate disarmed. */
        GATE,
        /** No baseline recorded for this {@code (gl, name)}. */
        NO_BASELINE,
        /** Baseline exists but byte size differs. */
        SIZE,
        /** Identity mode: the buffer object differs from the baseline. */
        BUFFER,
        /** Baseline exists but position/limit differs. */
        REGION,
        /** Content mode: meta matched but payload bytes differ. */
        CONTENT
    }

    /** Clear provenance, recorded per kind for the close marker. */
    enum ClearKind {
        CONTEXT,
        NON_SKIPPED,
        LIFECYCLE,
        EXCEPTION,
        THREAD
    }

    private final Compare compare;
    private final long maxSnapshotBytes;
    private Entry[] entries;
    private int[] pendingSlots;
    private int pendingCount;
    private int[] retainedRefSlots;
    private int retainedRefCount;
    private int clearGeneration = 1;
    private Entry candidate;
    private int candidateSlot = -1;
    // Preserve context-change accounting without pinning the host GL object.
    private java.lang.ref.WeakReference<Object> currentGl = new java.lang.ref.WeakReference<>(null);
    private int contextGeneration;
    private int currentGlHash;
    private Thread observedThread;
    private boolean clearedForRun = true;
    private boolean hasUploadedPending;
    private float[] floatCompareScratch;
    private double[] doubleCompareScratch;
    private long calls,
            elided,
            passed,
            clears,
            contextClears,
            nonSkippedClears,
            lifecycleClears,
            exceptionClears,
            threadClears,
            observerFailures,
            occupied,
            snapshotBudgetSkips;
    private long peakOccupied, failedInserts, grows;
    private final long[] kindCalls = new long[Kind.values().length];
    private final long[] kindElided = new long[Kind.values().length];
    private final long[] kindPassed = new long[Kind.values().length];
    private final long[] passReasons = new long[PassReason.values().length];
    private final AtomicLong fastGatePasses = new AtomicLong();
    private long compares, compareNanos, contentElided, snapshotBytes, snapshotBytesPeak;

    private static final class Entry {
        Object buffer, snapshot;
        int clearGeneration, contextGeneration, name, position, limit;
        long size, snapshotSize;
        boolean occupied, uploaded, confirmed, inPending, inRetainedRefs;
    }

    SkippedFrameUploadTracker() {
        this(Compare.IDENTITY);
    }

    SkippedFrameUploadTracker(final Compare compare) {
        this(compare, DEFAULT_SNAPSHOT_BUDGET);
    }

    SkippedFrameUploadTracker(final Compare compare, final long maxSnapshotBytes) {
        this.compare = compare;
        this.maxSnapshotBytes = maxSnapshotBytes;
        entries = newTable(INITIAL_SLOTS);
        pendingSlots = new int[INITIAL_SLOTS];
        retainedRefSlots = new int[INITIAL_SLOTS];
    }

    private boolean isOccupied(final Entry entry) {
        return entry.clearGeneration == clearGeneration;
    }

    private static Entry[] newTable(final int slots) {
        final Entry[] table = new Entry[slots];
        for (int i = 0; i < slots; i++) table[i] = new Entry();
        return table;
    }

    /**
     * Decides one guarded upload call. Returns {@code true} only for a provable
     * repeat under this experiment's rules; every other outcome records the
     * executed upload as the new baseline and returns {@code false}.
     */
    boolean consider(
            final Object gl,
            final int name,
            final long size,
            final Object buffer,
            final int position,
            final int limit,
            final boolean skipped,
            final boolean armed,
            final Kind kind) {
        candidate = null;
        candidateSlot = -1;
        calls++;
        if (kind != null) kindCalls[kind.ordinal()]++;
        try {
            if (!skipped || !armed) {
                if (!clearedForRun) {
                    clearedForRun = true;
                    clearAll(ClearKind.NON_SKIPPED);
                }
                passed++;
                if (kind != null) kindPassed[kind.ordinal()]++;
                passReasons[PassReason.GATE.ordinal()]++;
                return false;
            }
            // GL calls are expected on a single render thread; a second thread
            // means an unreviewed sharing pattern — clear and fail open.
            final Thread thread = Thread.currentThread();
            if (observedThread == null) {
                observedThread = thread;
            } else if (observedThread != thread) {
                observedThread = thread;
                observerFailures++;
                clearAll(ClearKind.THREAD);
            }
            if (gl != currentGl.get()) {
                currentGl = new java.lang.ref.WeakReference<>(gl);
                currentGlHash = System.identityHashCode(gl);
                if (++contextGeneration == 0) contextGeneration = 1;
                clearAll(ClearKind.CONTEXT);
            }
            clearedForRun = false;
            int slot = locate(name);
            if (slot < 0) {
                slot = growAndLocate(name);
                if (slot < 0) {
                    failedInserts++;
                    passed++;
                    if (kind != null) kindPassed[kind.ordinal()]++;
                    passReasons[PassReason.NO_BASELINE.ordinal()]++;
                    return false;
                }
            }
            final Entry entry = entries[slot];
            final boolean matched = isOccupied(entry)
                    && entry.confirmed
                    && entry.contextGeneration == contextGeneration
                    && entry.name == name;
            final PassReason reason;
            final boolean elide;
            if (!matched) {
                reason = PassReason.NO_BASELINE;
                elide = false;
            } else if (entry.size != size) {
                reason = PassReason.SIZE;
                elide = false;
            } else if (entry.position != position || entry.limit != limit) {
                reason = PassReason.REGION;
                elide = false;
            } else if (compare == Compare.CONTENT) {
                // Always compare bytes in content mode: the host can refill the
                // same buffer object in place, so identity alone proves nothing.
                reason = null;
                elide = contentEqual(entry, (Buffer) buffer);
                if (!elide) {
                    refreshSnapshot(slot, entry, (Buffer) buffer, size);
                    record(slot, entry, name, size, retained(buffer), position, limit);
                    passed++;
                    if (kind != null) kindPassed[kind.ordinal()]++;
                    passReasons[PassReason.CONTENT.ordinal()]++;
                    return false;
                }
                contentElided++;
            } else if (entry.buffer == buffer) {
                reason = null;
                elide = true;
            } else {
                reason = PassReason.BUFFER;
                elide = false;
            }
            if (elide) {
                elided++;
                if (kind != null) kindElided[kind.ordinal()]++;
                return true;
            }
            if (compare == Compare.CONTENT) {
                refreshSnapshot(slot, entry, (Buffer) buffer, size);
            }
            record(slot, entry, name, size, retained(buffer), position, limit);
            passed++;
            if (kind != null) kindPassed[kind.ordinal()]++;
            passReasons[reason.ordinal()]++;
            return false;
        } catch (Throwable observerFailure) {
            FatalErrors.rethrowIfFatal(observerFailure);
            observerFailures++;
            try {
                clearAll(ClearKind.EXCEPTION);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
            }
            return false;
        }
    }

    /** Returns true when the last consult recorded an unconfirmed baseline candidate. */
    boolean hasPendingCandidate() {
        return candidate != null;
    }

    /** Returns the number of staged uploads awaiting a real GL error check. */
    int pendingUploadCount() {
        return pendingCount;
    }

    /** Clears once on transition from a skipped run to an active/disarmed frame. */
    void markNonSkippedClear() {
        if (!clearedForRun) {
            clearedForRun = true;
            clearAll(ClearKind.NON_SKIPPED);
        }
    }

    /** Lock-free accounting for bridge-level gate short-circuits on active/disarmed frames. */
    void recordFastGatePass() {
        fastGatePasses.incrementAndGet();
    }

    /** Normal native return only stages a candidate; it does not prove GL success. */
    void uploadReturned(final Object gl) {
        final Entry pending = candidate;
        final int slot = candidateSlot;
        candidate = null;
        candidateSlot = -1;
        if (pending == null) return; // No snapshot/table slot: native upload remains untracked.
        if (isOccupied(pending)
                && slot >= 0
                && slot < entries.length
                && entries[slot] == pending
                && pending.contextGeneration == contextGeneration
                && gl != null
                && gl == currentGl.get()
                && observedThread == Thread.currentThread()) {
            pending.uploaded = true;
            hasUploadedPending = true;
            if (!pending.inPending) {
                pending.inPending = true;
                pendingSlots[pendingCount++] = slot;
            }
        } else {
            clearAll(ClearKind.EXCEPTION);
        }
    }

    /** Observes an existing real GL check, never a synthetic deferred-check zero. */
    void checkedError(final Object gl, final int error) {
        if (error != 0 || observedThread != Thread.currentThread()) {
            clearAll(ClearKind.EXCEPTION);
            return;
        }
        if (!hasUploadedPending || pendingCount == 0 || gl == null || gl != currentGl.get()) return;
        for (int i = 0; i < pendingCount; i++) {
            final Entry entry = entries[pendingSlots[i]];
            entry.inPending = false;
            if (isOccupied(entry) && entry.contextGeneration == contextGeneration && entry.uploaded) {
                entry.confirmed = true;
                entry.uploaded = false;
            }
        }
        pendingCount = 0;
        hasUploadedPending = false;
    }

    /** External clear notification (buffer lifecycle or upload exception). */
    void clearedExternally(final ClearKind kind) {
        clearAll(kind);
    }

    /** Observer-side bookkeeping failure: count it and clear, never elide. */
    void observerFailed() {
        observerFailures++;
        try {
            clearAll(ClearKind.EXCEPTION);
        } catch (Throwable ignored) {
            FatalErrors.rethrowIfFatal(ignored);
        }
    }

    /**
     * CONTENT mode matches on the snapshot alone — the live host buffer is
     * never consulted again, so it is not retained (a strong reference would
     * pin the host's direct buffer long after the entry is stale). IDENTITY
     * mode still needs the object for the {@code ==} match.
     */
    private Object retained(final Object buffer) {
        return compare == Compare.CONTENT ? null : buffer;
    }

    private void trackRetainedRef(final int slot, final Entry entry) {
        if (!entry.inRetainedRefs) {
            entry.inRetainedRefs = true;
            retainedRefSlots[retainedRefCount++] = slot;
        }
    }

    private void record(
            final int slot,
            final Entry entry,
            final int name,
            final long size,
            final Object buffer,
            final int position,
            final int limit) {
        entry.confirmed = false;
        entry.uploaded = false;
        candidate = entry;
        candidateSlot = slot;
        entry.contextGeneration = contextGeneration;
        entry.name = name;
        entry.size = size;
        entry.buffer = buffer;
        entry.position = position;
        entry.limit = limit;
        if (buffer != null) {
            trackRetainedRef(slot, entry);
        }
        if (!isOccupied(entry)) {
            entry.clearGeneration = clearGeneration;
            entry.occupied = true;
            entry.inPending = false;
            occupied++;
            if (occupied > peakOccupied) peakOccupied = occupied;
        }
    }

    private boolean contentEqual(final Entry entry, final Buffer buffer) {
        final Buffer snapshot = (Buffer) entry.snapshot;
        // Compare by element type: the snapshot is a heap copy while the host
        // payload is a direct buffer — class identity must not be consulted.
        if (snapshot == null || snapshot.remaining() != buffer.remaining()) {
            return false;
        }
        final long started = System.nanoTime();
        try {
            if (snapshot instanceof ByteBuffer s && buffer instanceof ByteBuffer c) {
                return s.mismatch(c) < 0;
            } else if (snapshot instanceof IntBuffer s && buffer instanceof IntBuffer c) {
                return s.mismatch(c) < 0;
            } else if (snapshot instanceof FloatBuffer s && buffer instanceof FloatBuffer c) {
                return floatsBitwiseEqual(s, c);
            } else if (snapshot instanceof ShortBuffer s && buffer instanceof ShortBuffer c) {
                return s.mismatch(c) < 0;
            } else if (snapshot instanceof LongBuffer s && buffer instanceof LongBuffer c) {
                return s.mismatch(c) < 0;
            } else if (snapshot instanceof DoubleBuffer s && buffer instanceof DoubleBuffer c) {
                return doublesBitwiseEqual(s, c);
            } else if (snapshot instanceof CharBuffer s && buffer instanceof CharBuffer c) {
                return s.mismatch(c) < 0;
            }
            return false;
        } finally {
            compares++;
            compareNanos += System.nanoTime() - started;
        }
    }

    /**
     * Raw-bit comparison: {@link FloatBuffer#mismatch} treats signed zeros and
     * different NaN payloads as equal, although their uploaded bits differ.
     * {@code floatToRawIntBits} preserves the payload bits (and signed zero) while
     * bulk-copying direct buffers into a reusable scratch array.
     */
    private boolean floatsBitwiseEqual(final FloatBuffer snapshot, final FloatBuffer current) {
        final int remaining = snapshot.remaining();
        final float[] snapArr = snapshot.array();
        final int snapOff = snapshot.arrayOffset() + snapshot.position();
        if (current.hasArray()) {
            final float[] currArr = current.array();
            final int currOff = current.arrayOffset() + current.position();
            for (int i = 0; i < remaining; i++) {
                if (Float.floatToRawIntBits(snapArr[snapOff + i]) != Float.floatToRawIntBits(currArr[currOff + i])) {
                    return false;
                }
            }
            return true;
        }
        float[] scratch = floatCompareScratch;
        if (scratch == null) {
            scratch = new float[COMPARE_CHUNK_FLOATS];
            floatCompareScratch = scratch;
        }
        final int currPos = current.position();
        int offset = 0;
        while (offset < remaining) {
            final int chunk = Math.min(remaining - offset, scratch.length);
            current.get(currPos + offset, scratch, 0, chunk);
            final int snapBase = snapOff + offset;
            for (int i = 0; i < chunk; i++) {
                if (Float.floatToRawIntBits(snapArr[snapBase + i]) != Float.floatToRawIntBits(scratch[i])) {
                    return false;
                }
            }
            offset += chunk;
        }
        return true;
    }

    /** Raw-bit comparison; see {@link #floatsBitwiseEqual}. */
    private boolean doublesBitwiseEqual(final DoubleBuffer snapshot, final DoubleBuffer current) {
        final int remaining = snapshot.remaining();
        final double[] snapArr = snapshot.array();
        final int snapOff = snapshot.arrayOffset() + snapshot.position();
        if (current.hasArray()) {
            final double[] currArr = current.array();
            final int currOff = current.arrayOffset() + current.position();
            for (int i = 0; i < remaining; i++) {
                if (Double.doubleToRawLongBits(snapArr[snapOff + i])
                        != Double.doubleToRawLongBits(currArr[currOff + i])) {
                    return false;
                }
            }
            return true;
        }
        double[] scratch = doubleCompareScratch;
        if (scratch == null) {
            scratch = new double[COMPARE_CHUNK_DOUBLES];
            doubleCompareScratch = scratch;
        }
        final int currPos = current.position();
        int offset = 0;
        while (offset < remaining) {
            final int chunk = Math.min(remaining - offset, scratch.length);
            current.get(currPos + offset, scratch, 0, chunk);
            final int snapBase = snapOff + offset;
            for (int i = 0; i < chunk; i++) {
                if (Double.doubleToRawLongBits(snapArr[snapBase + i]) != Double.doubleToRawLongBits(scratch[i])) {
                    return false;
                }
            }
            offset += chunk;
        }
        return true;
    }

    /**
     * Stores a same-element-type heap copy of the buffer's remaining region
     * for later raw-bit comparisons, reusing the existing snapshot buffer when
     * its element type and capacity fit the incoming payload.
     */
    private void refreshSnapshot(final int slot, final Entry entry, final Buffer buffer, final long size) {
        final long previousSize = isOccupied(entry) ? entry.snapshotSize : 0L;
        // An older snapshot must never be confirmed as the newly uploaded payload.
        if (snapshotBytes - previousSize + size > maxSnapshotBytes) {
            snapshotBudgetSkips++;
            snapshotBytes -= previousSize;
            entry.snapshot = null;
            entry.snapshotSize = 0;
            return;
        }
        final int remaining = buffer.remaining();
        final Object existing = isOccupied(entry) ? entry.snapshot : null;
        final Buffer copy;
        if (buffer instanceof ByteBuffer b) {
            final ByteBuffer dst = existing instanceof ByteBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : ByteBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else if (buffer instanceof IntBuffer b) {
            final IntBuffer dst = existing instanceof IntBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : IntBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else if (buffer instanceof FloatBuffer b) {
            final FloatBuffer dst = existing instanceof FloatBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : FloatBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else if (buffer instanceof ShortBuffer b) {
            final ShortBuffer dst = existing instanceof ShortBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : ShortBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else if (buffer instanceof LongBuffer b) {
            final LongBuffer dst = existing instanceof LongBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : LongBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else if (buffer instanceof DoubleBuffer b) {
            final DoubleBuffer dst = existing instanceof DoubleBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : DoubleBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else if (buffer instanceof CharBuffer b) {
            final CharBuffer dst = existing instanceof CharBuffer prev && prev.capacity() >= remaining
                    ? prev
                    : CharBuffer.allocate(remaining);
            dst.clear();
            dst.put(0, b, b.position(), remaining);
            dst.limit(remaining);
            copy = dst;
        } else {
            snapshotBytes -= previousSize;
            entry.snapshot = null;
            entry.snapshotSize = 0;
            return;
        }
        snapshotBytes += size - previousSize;
        if (snapshotBytes > snapshotBytesPeak) snapshotBytesPeak = snapshotBytes;
        entry.snapshot = copy;
        entry.snapshotSize = size;
        trackRetainedRef(slot, entry);
    }

    private int locate(final int name) {
        int slot = mix(currentGlHash ^ name) & (entries.length - 1);
        for (int probe = 0; probe < PROBES; probe++, slot = (slot + 1) & (entries.length - 1)) {
            final Entry entry = entries[slot];
            if (!isOccupied(entry) || (entry.contextGeneration == contextGeneration && entry.name == name)) return slot;
        }
        return -1;
    }

    /**
     * Doubles the table (bounded by {@link #MAX_SLOTS}) and rehashes the live
     * entries, then retries {@link #locate}. Returns -1 only at the cap with
     * every probed slot occupied.
     */
    private int growAndLocate(final int name) {
        while (entries.length < MAX_SLOTS) {
            final int newCapacity = Math.min(entries.length * 2, MAX_SLOTS);
            final Entry[] bigger = newTable(newCapacity);
            final int[] newPending = new int[newCapacity];
            final int[] newRetained = new int[newCapacity];
            int newPendingCount = 0;
            int newRetainedCount = 0;
            for (final Entry entry : entries) {
                if (!isOccupied(entry)) continue;
                int slot = mix(currentGlHash ^ entry.name) & (newCapacity - 1);
                while (bigger[slot].clearGeneration == clearGeneration) slot = (slot + 1) & (newCapacity - 1);
                final Entry moved = bigger[slot];
                moved.clearGeneration = clearGeneration;
                moved.contextGeneration = entry.contextGeneration;
                moved.name = entry.name;
                moved.size = entry.size;
                moved.buffer = entry.buffer;
                moved.position = entry.position;
                moved.limit = entry.limit;
                moved.snapshot = entry.snapshot;
                moved.snapshotSize = entry.snapshotSize;
                moved.uploaded = entry.uploaded;
                moved.confirmed = entry.confirmed;
                moved.occupied = true;
                if (moved.uploaded && !moved.confirmed) {
                    moved.inPending = true;
                    newPending[newPendingCount++] = slot;
                }
                if (moved.buffer != null || moved.snapshot != null) {
                    moved.inRetainedRefs = true;
                    newRetained[newRetainedCount++] = slot;
                }
            }
            entries = bigger;
            pendingSlots = newPending;
            pendingCount = newPendingCount;
            hasUploadedPending = newPendingCount > 0;
            retainedRefSlots = newRetained;
            retainedRefCount = newRetainedCount;
            grows++;
            final int slot = locate(name);
            if (slot >= 0) return slot;
        }
        return -1;
    }

    private static int mix(final int value) {
        int mixed = value;
        mixed ^= mixed >>> 16;
        mixed *= 0x7feb352d;
        mixed ^= mixed >>> 15;
        return mixed;
    }

    private void resetAllSlots() {
        for (final Entry entry : entries) {
            entry.clearGeneration = 0;
            entry.occupied = false;
            entry.uploaded = false;
            entry.confirmed = false;
            entry.inPending = false;
            entry.inRetainedRefs = false;
            entry.contextGeneration = 0;
            entry.buffer = null;
            entry.snapshot = null;
            entry.snapshotSize = 0;
        }
        retainedRefCount = 0;
    }

    private void clearAll(final ClearKind kind) {
        candidate = null;
        candidateSlot = -1;
        hasUploadedPending = false;
        pendingCount = 0;
        if (++clearGeneration == 0) {
            clearGeneration = 1;
            resetAllSlots();
        } else if (retainedRefCount > 0) {
            for (int i = 0; i < retainedRefCount; i++) {
                final Entry entry = entries[retainedRefSlots[i]];
                entry.buffer = null;
                entry.snapshot = null;
                entry.snapshotSize = 0;
                entry.occupied = false;
                entry.inRetainedRefs = false;
            }
            retainedRefCount = 0;
        }
        snapshotBytes = 0;
        occupied = 0L;
        clears++;
        switch (kind) {
            case CONTEXT -> contextClears++;
            case NON_SKIPPED -> {
                clearedForRun = true;
                nonSkippedClears++;
            }
            case LIFECYCLE -> lifecycleClears++;
            case EXCEPTION -> exceptionClears++;
            case THREAD -> threadClears++;
        }
    }

    /** Work counts only; no interaction benefit is inferred from them. */
    Map<String, Long> snapshot(final boolean armed) {
        final long fastGate = fastGatePasses.get();
        final Map<String, Long> result = new java.util.LinkedHashMap<>();
        result.put("calls", calls + fastGate);
        result.put("elided", elided);
        result.put("passed", passed + fastGate);
        result.put("clears", clears);
        result.put("contextClears", contextClears);
        result.put("nonSkippedClears", nonSkippedClears);
        result.put("lifecycleClears", lifecycleClears);
        result.put("exceptionClears", exceptionClears);
        result.put("threadClears", threadClears);
        result.put("observerFailures", observerFailures);
        result.put("snapshotBudgetSkips", snapshotBudgetSkips);
        result.put("entries", occupied);
        result.put("capacity", (long) entries.length);
        result.put("peakEntries", peakOccupied);
        result.put("failedInserts", failedInserts);
        result.put("grows", grows);
        result.put("armed", armed ? 1L : 0L);
        result.put("floatCalls", kindCalls[Kind.FLOAT.ordinal()]);
        result.put("floatElided", kindElided[Kind.FLOAT.ordinal()]);
        result.put("floatPassed", kindPassed[Kind.FLOAT.ordinal()]);
        result.put("indexCalls", kindCalls[Kind.INDEX.ordinal()]);
        result.put("indexElided", kindElided[Kind.INDEX.ordinal()]);
        result.put("indexPassed", kindPassed[Kind.INDEX.ordinal()]);
        result.put("passGate", passReasons[PassReason.GATE.ordinal()] + fastGate);
        result.put("passNoBaseline", passReasons[PassReason.NO_BASELINE.ordinal()]);
        result.put("passSize", passReasons[PassReason.SIZE.ordinal()]);
        result.put("passBuffer", passReasons[PassReason.BUFFER.ordinal()]);
        result.put("passRegion", passReasons[PassReason.REGION.ordinal()]);
        result.put("passContent", passReasons[PassReason.CONTENT.ordinal()]);
        result.put("compares", compares);
        result.put("compareNanos", compareNanos);
        result.put("contentElided", contentElided);
        result.put("snapshotBytes", snapshotBytes);
        result.put("snapshotBytesPeak", snapshotBytesPeak);
        result.put("mode", compare == Compare.CONTENT ? 1L : 0L);
        return Map.copyOf(result);
    }
}
