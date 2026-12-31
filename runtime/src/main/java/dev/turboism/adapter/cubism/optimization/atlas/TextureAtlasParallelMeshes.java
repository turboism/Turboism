package dev.turboism.adapter.cubism.optimization.atlas;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.core.reflect.CodeSources;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.invoke.WrongMethodTypeException;
import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/** Runs full Delaunay triangulation off EDT and returns compact apply-ready edge/index arrays. */
public final class TextureAtlasParallelMeshes implements AutoCloseable {

    private static final int MAX_WORKERS_CAP = 12;
    private static final int MIN_WORKERS = 2;
    private static final int MAX_QUEUE_CAPACITY = 65_536;
    private static final Duration IDLE_KEEP_ALIVE = Duration.ofSeconds(30);
    static final int MIN_POINTS = 48;
    static final int MIN_SMALL_MESH_POINTS = 3;
    static final int SMALL_BATCH_MAX_MESHES = 16;
    static final int SMALL_BATCH_TARGET_POINTS = 256;
    static final int SMALL_BATCH_MIN_MESHES = 4;
    private static final int MAX_IN_FLIGHT_POINTS = 256_000;
    private static final int MAX_TOTAL_PREPARED_POINTS = 4_000_000;
    private static final int TRIANGLE_EDGES = 3;
    static final long DEFAULT_IN_FLIGHT_WAIT_MILLIS = 30_000L;
    private static volatile long inFlightWaitMillis = DEFAULT_IN_FLIGHT_WAIT_MILLIS;
    private static final String WORKER_NAME = "turboism-texture-atlas-mesh";
    private static final String LOG_COMPONENT = "texture-atlas-mesh";
    private static final String PREPARATION_FAILED = "Could not prepare an atlas mesh for parallel triangulation";
    private static final String SOLVE_FAILED = "Parallel atlas triangulation failed, using the native solver";
    private static final String SOURCE_PACKAGE = "com.live2d.cubism.doc.model.";
    private static final String ART_MESH = SOURCE_PACKAGE + "drawable.artMesh.CArtMeshSource";
    private static final String ART_PATH = SOURCE_PACKAGE + "drawable.artPath.CArtPathSource";
    private static final String PROGRESS_DEFAULT = OptimizationCommonHostNames.PROGRESS_DEFAULT;
    private static final String DEFAULT_PROGRESS_METHOD = OptimizationCommonHostNames.DEFAULT_PROGRESS_METHOD;
    private static final String DELAUNAY_SOLVER_SUFFIX = OptimizationAtlasHostNames.DELAUNAY_SOLVER_SUFFIX;
    private static final String BRUSH_METHOD = hostSymbol("artPathSource.getBrush");
    private static final String TEXTURE_INPUT_METHOD = hostSymbol("cArtPathBrush.getTextureInput");
    private static final String EDITABLE_MESH_METHOD = hostSymbol("cArtMeshSource.getEditableMesh");
    private static final String DELAUNAY_METHOD = hostSymbol("gEditableMesh2.getUseDelaunayTriangulation");
    private static final String EDGE_REVISION_METHOD = hostSymbol("gEditableMesh2.getEdgeEditVersion");
    private static final String POSITION_REVISION_METHOD = hostSymbol("gEditableMesh2.getPostionEditVersion");
    private static final String CACHED_REVISION_METHOD = hostSymbol("gEditableMesh2.getCacheVersionGlIndicesCore");
    private static final String POINT_COUNT_METHOD = hostSymbol("gPointRenderer.getPointCount");
    private static final String PROGRESS_PACKAGE_PREFIX =
            TextureAtlasMeshSolverTransformer.PROGRESS_PACKAGE_PREFIX.replace('/', '.');
    private static final int APPLY_PARAMETER_COUNT = 4;
    private static final int PROGRESS_PARAMETER_INDEX = 3;
    private static final String APPLY_METHOD = OptimizationCommonHostNames.APPLY_METHOD2;
    private static final String SOLVER_CONTEXT_METHOD = OptimizationCommonHostNames.SOLVER_CONTEXT_METHOD;
    private static final String SOLVER_SOLVE_METHOD = OptimizationCommonHostNames.SOLVER_SOLVE_METHOD;
    private static final String CONTEXT_SET_POINTS_METHOD = OptimizationCommonHostNames.CONTEXT_SET_POINTS_METHOD;
    private static final String CONTEXT_ADD_EDGE_METHOD = OptimizationCommonHostNames.CONTEXT_ADD_EDGE_METHOD;
    private static final String CONTEXT_SET_CONTOURS_METHOD = OptimizationCommonHostNames.CONTEXT_SET_CONTOURS_METHOD;
    private static final String CONTEXT_TRIANGLES_METHOD = OptimizationAtlasHostNames.CONTEXT_TRIANGLES_METHOD;

    private static final ReflectCaches.PerClassCache<Optional<Host>> HOST = ReflectCaches.perClass(meshOps -> {
        try {
            return Host.reviewed(meshOps);
        } catch (ReflectiveOperationException
                | IOException
                | LinkageError
                | SecurityException
                | WrongMethodTypeException unsupported) {
            return Optional.empty();
        }
    });
    private static final Map<ClassLoader, ThreadPoolExecutor> SHARED_POOLS = new WeakHashMap<>();
    private static final ThreadLocal<Boolean> WORKER = new ThreadLocal<>();

    private final IdentityHashMap<Object, PreparedTask> prepared = new IdentityHashMap<>();
    private final List<Future<?>> submittedTasks = new ArrayList<>();
    private final PointBudget inFlightBudget = new PointBudget(MAX_IN_FLIGHT_POINTS);
    private ExecutorService executor;
    private Host host;

    static ThreadPoolExecutor sharedPool(final ClassLoader loader) {
        synchronized (SHARED_POOLS) {
            ThreadPoolExecutor pool = SHARED_POOLS.get(loader);
            if (pool == null || pool.isShutdown()) {
                pool = createSharedPool(loader);
                SHARED_POOLS.put(loader, pool);
            }
            return pool;
        }
    }

    private static ThreadPoolExecutor createSharedPool(final ClassLoader loader) {
        final int cpus = Runtime.getRuntime().availableProcessors();
        final int workerCount = Math.min(MAX_WORKERS_CAP, Math.max(MIN_WORKERS, cpus - 1));
        return RuntimeThreads.boundedElasticLane(
                workerCount,
                RuntimeThreads.linkedQueue(MAX_QUEUE_CAPACITY),
                IDLE_KEEP_ALIVE,
                weakLoaderDaemonThreads(WORKER_NAME, loader));
    }

    private static ThreadFactory weakLoaderDaemonThreads(final String prefix, final ClassLoader loader) {
        final ThreadFactory base = RuntimeThreads.daemonThreads(prefix);
        final WeakReference<ClassLoader> loaderRef = new WeakReference<>(loader);
        return runnable -> {
            final Thread thread = base.newThread(runnable);
            final ClassLoader resolved = loaderRef.get();
            if (resolved != null) {
                thread.setContextClassLoader(resolved);
            }
            return thread;
        };
    }

    static boolean onWorker() {
        return WORKER.get() != null;
    }

    static void setInFlightWaitMillisForTest(final long waitMillis) {
        inFlightWaitMillis = Math.max(0L, waitMillis);
    }

    static void resetInFlightWaitMillisForTest() {
        inFlightWaitMillis = DEFAULT_IN_FLIGHT_WAIT_MILLIS;
    }

    /**
     * Starts full off-EDT mesh triangulation tasks before the host builds its edit layers.
     *
     * @param drawables the drawables
     * @param meshOps the mesh ops
     */
    public static void preload(final Map<?, ?> drawables, final Class<?> meshOps) {
        final TextureAtlasParallelMeshes batch = TextureAtlasLoading.meshBatch();
        if (batch == null || batch.host != null || drawables == null) return;
        try {
            HOST.get(meshOps).ifPresent(admitted -> batch.prepare(drawables, admitted));
        } catch (RuntimeException failure) {
            RuntimeDiagnostics.error(LOG_COMPONENT, PREPARATION_FAILED, failure);
        }
    }

    /**
     * Applies a finished off-EDT result directly in {@code GEditableMesh2.updateIndices}, skipping native solve.
     *
     * @param mesh the mesh
     * @return {@code true} if try apply prepared succeeds
     */
    public static boolean tryApplyPrepared(final Object mesh) {
        final TextureAtlasParallelMeshes batch = TextureAtlasLoading.meshBatch();
        if (batch == null || batch.host == null || mesh == null) return false;
        return batch.applyPrepared(mesh);
    }

    boolean isPrepared(final Object mesh) {
        return prepared.containsKey(mesh);
    }

    private void prepare(final Map<?, ?> drawables, final Host admitted) {
        host = admitted;
        final int cpus = Runtime.getRuntime().availableProcessors();
        if (cpus < MIN_WORKERS) return;

        final List<Candidate> largeMeshes = new ArrayList<>();
        final List<Candidate> smallMeshes = new ArrayList<>();
        final Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (final Object group : drawables.values()) {
            if (!(group instanceof Iterable<?> sources)) continue;
            for (final Object source : sources) {
                try {
                    final Object mesh = admitted.findMesh(source);
                    if (mesh == null || !seen.add(mesh) || !admitted.needsDelaunayTriangulation(mesh)) continue;
                    final int pointCount = (int) admitted.pointCount().invokeExact(mesh);
                    if (pointCount >= MIN_POINTS) {
                        largeMeshes.add(new Candidate(mesh, pointCount, admitted.revision(mesh)));
                    } else if (pointCount >= MIN_SMALL_MESH_POINTS) {
                        smallMeshes.add(new Candidate(mesh, pointCount, admitted.revision(mesh)));
                    }
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    RuntimeDiagnostics.error(LOG_COMPONENT, PREPARATION_FAILED, failure);
                }
            }
        }
        if (largeMeshes.isEmpty() && smallMeshes.size() < SMALL_BATCH_MIN_MESHES) return;

        largeMeshes.sort(Comparator.comparingInt(Candidate::pointCount).reversed());
        smallMeshes.sort(Comparator.comparingInt(Candidate::pointCount).reversed());

        long remainingPreparedBudget = MAX_TOTAL_PREPARED_POINTS;
        final List<Candidate> scheduledLarge = new ArrayList<>(largeMeshes.size());
        for (final Candidate candidate : largeMeshes) {
            if (candidate.pointCount() > remainingPreparedBudget) continue;
            remainingPreparedBudget -= candidate.pointCount();
            scheduledLarge.add(candidate);
        }
        final List<Candidate> scheduledSmall = new ArrayList<>(smallMeshes.size());
        for (final Candidate candidate : smallMeshes) {
            if (candidate.pointCount() > remainingPreparedBudget) continue;
            remainingPreparedBudget -= candidate.pointCount();
            scheduledSmall.add(candidate);
        }

        final List<List<Candidate>> smallBatches = packSmallBatches(scheduledSmall, scheduledLarge.isEmpty());
        if (scheduledLarge.size() + smallBatches.size() < MIN_WORKERS) return;

        executor = sharedPool(admitted.loader());

        for (final Candidate candidate : scheduledLarge) {
            final Object mesh = candidate.mesh();
            final int points = candidate.pointCount();
            final Revision revision = candidate.revision();
            final AtomicBoolean started = new AtomicBoolean();
            try {
                final Future<PreparedResult> future =
                        executor.submit(() -> solveOffEdt(admitted, mesh, points, revision, started));
                submittedTasks.add(future);
                prepared.put(mesh, new PreparedTask(revision, future, started, true));
            } catch (RejectedExecutionException rejected) {
                RuntimeDiagnostics.error(LOG_COMPONENT, PREPARATION_FAILED, rejected);
                return;
            }
        }

        for (final List<Candidate> batch : smallBatches) {
            final List<BatchedItem> items = new ArrayList<>(batch.size());
            int batchPoints = 0;
            for (final Candidate candidate : batch) {
                items.add(new BatchedItem(candidate, new CompletableFuture<>(), new AtomicBoolean()));
                batchPoints += candidate.pointCount();
            }
            final int permitPoints = batchPoints;
            try {
                final Future<?> taskFuture = executor.submit(() -> solveBatchOffEdt(admitted, items, permitPoints));
                submittedTasks.add(taskFuture);
                for (final BatchedItem item : items) {
                    prepared.put(
                            item.candidate().mesh(),
                            new PreparedTask(item.candidate().revision(), item.future(), item.started(), false));
                }
            } catch (RejectedExecutionException rejected) {
                RuntimeDiagnostics.error(LOG_COMPONENT, PREPARATION_FAILED, rejected);
                break;
            }
        }
    }

    static List<List<Candidate>> packSmallBatches(final List<Candidate> smallMeshes, final boolean smallOnly) {
        if (smallMeshes.isEmpty()) {
            return List.of();
        }
        if (smallOnly && smallMeshes.size() < SMALL_BATCH_MIN_MESHES) {
            return List.of();
        }
        final List<List<Candidate>> batches = new ArrayList<>();
        List<Candidate> current = new ArrayList<>(SMALL_BATCH_MAX_MESHES);
        int currentPoints = 0;
        for (final Candidate candidate : smallMeshes) {
            if (!current.isEmpty()
                    && (current.size() >= SMALL_BATCH_MAX_MESHES
                            || currentPoints + candidate.pointCount() > SMALL_BATCH_TARGET_POINTS)) {
                batches.add(current);
                current = new ArrayList<>(SMALL_BATCH_MAX_MESHES);
                currentPoints = 0;
            }
            current.add(candidate);
            currentPoints += candidate.pointCount();
        }
        if (!current.isEmpty()) {
            batches.add(current);
        }
        if (smallOnly && batches.size() < MIN_WORKERS && smallMeshes.size() >= SMALL_BATCH_MIN_MESHES) {
            final int split = smallMeshes.size() / MIN_WORKERS;
            final List<List<Candidate>> balanced = new ArrayList<>(MIN_WORKERS);
            balanced.add(new ArrayList<>(smallMeshes.subList(0, split)));
            balanced.add(new ArrayList<>(smallMeshes.subList(split, smallMeshes.size())));
            return balanced;
        }
        return batches;
    }

    private void solveBatchOffEdt(final Host admitted, final List<BatchedItem> items, final int batchPoints) {
        final int permitCost = Math.min(Math.max(1, batchPoints), MAX_IN_FLIGHT_POINTS);
        boolean acquired = false;
        try {
            inFlightBudget.acquire(permitCost);
            acquired = true;
            WORKER.set(Boolean.TRUE);
            for (int i = 0; i < items.size(); i++) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                final BatchedItem item = items.get(i);
                final CompletableFuture<PreparedResult> future = item.future();
                if (future.isCancelled()) {
                    continue;
                }
                item.started().set(true);
                try {
                    final Candidate candidate = item.candidate();
                    final PreparedResult result = solveMesh(admitted, candidate.mesh(), candidate.revision());
                    future.complete(result);
                } catch (Throwable failure) {
                    // @containment-exempt: settle future before rethrowIfFatal so fatal Error reaches caller instead of
                    // CancellationException
                    future.completeExceptionally(failure);
                    FatalErrors.rethrowIfFatal(failure);
                }
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } finally {
            WORKER.remove();
            if (acquired) {
                inFlightBudget.release(permitCost);
            }
            for (int i = 0; i < items.size(); i++) {
                final CompletableFuture<PreparedResult> future = items.get(i).future();
                if (!future.isDone()) {
                    future.cancel(false);
                }
            }
        }
    }

    private PreparedResult solveOffEdt(
            final Host admitted,
            final Object mesh,
            final int pointCount,
            final Revision expectedRevision,
            final AtomicBoolean started)
            throws Exception {
        final int permitCost = Math.min(pointCount, MAX_IN_FLIGHT_POINTS);
        inFlightBudget.acquire(permitCost);
        started.set(true);
        WORKER.set(Boolean.TRUE);
        try {
            return solveMesh(admitted, mesh, expectedRevision);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw FatalErrors.propagate(failure);
        } finally {
            WORKER.remove();
            inFlightBudget.release(permitCost);
        }
    }

    private static PreparedResult solveMesh(final Host admitted, final Object mesh, final Revision expectedRevision)
            throws Throwable {
        if (!expectedRevision.equals(admitted.revision(mesh))) {
            return PreparedResult.STALE;
        }
        final TextureAtlasMeshFastOps.OutlineSnapshot snapshot = TextureAtlasMeshFastOps.extractOutlinesAndPoints(mesh);
        final List<int[]> contours = snapshot.contours();
        if (contours.isEmpty()) {
            return PreparedResult.EMPTY_CONTOURS;
        }

        final Object solver = admitted.newSolver();
        final Object ctx = admitted.solverContext().invokeExact(solver);
        admitted.contextSetPoints().invokeExact(ctx, snapshot.points());
        final int[] fixedEdgeU = snapshot.fixedEdgeU();
        final int[] fixedEdgeV = snapshot.fixedEdgeV();
        for (int i = 0; i < fixedEdgeU.length; i++) {
            admitted.contextAddEdge().invokeExact(ctx, fixedEdgeU[i], fixedEdgeV[i]);
        }
        admitted.contextSetContours().invokeExact(ctx, contours);
        admitted.solverSolve().invokeExact(solver, admitted.progress());

        final int[][] triangles = (int[][]) admitted.contextTriangles().invokeExact(ctx);
        final boolean cwFlag = TextureAtlasMeshFastOps.queryCwPatchFlag(mesh);
        final int[] cachedIndices =
                TextureAtlasMeshFastOps.orientTriangleIndices(triangles, snapshot.positionsXY(), cwFlag);
        final int[] uniqueEdgePairs = TextureAtlasMeshFastOps.deduplicateTriangleEdges(triangles);
        return new PreparedResult(false, false, cachedIndices, uniqueEdgePairs, triangles.length * TRIANGLE_EDGES);
    }

    private boolean applyPrepared(final Object mesh) {
        final PreparedTask entry = prepared.remove(mesh);
        if (entry == null) return false;
        try {
            if (!entry.revision().equals(host.revision(mesh))) {
                entry.future().cancel(entry.interruptOnCancel());
                return false;
            }
            final PreparedResult result = awaitPreparedNonBlockingOrBounded(entry);
            if (result == null || result.stale() || result.emptyContours()) {
                return false;
            }
            if (!entry.revision().equals(host.revision(mesh))) {
                return false;
            }
            return TextureAtlasMeshFastOps.applyPrepared(
                    mesh, result.cachedIndices(), result.uniqueEdgePairs(), result.triEdgeCallCount());
        } catch (CancellationException | TimeoutException declined) {
            return false;
        } catch (ExecutionException failure) {
            final Throwable cause = failure.getCause();
            FatalErrors.rethrowIfFatal(cause);
            RuntimeDiagnostics.error(LOG_COMPONENT, SOLVE_FAILED, cause);
            return false;
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            RuntimeDiagnostics.error(LOG_COMPONENT, SOLVE_FAILED, failure);
            return false;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.error(LOG_COMPONENT, SOLVE_FAILED, failure);
            return false;
        }
    }

    static PreparedResult awaitPreparedNonBlockingOrBounded(final PreparedTask entry)
            throws InterruptedException, ExecutionException, TimeoutException {
        final Future<PreparedResult> future = entry.future();
        if (future.isDone()) {
            return future.get(0L, TimeUnit.NANOSECONDS);
        }
        if (!entry.started().get()) {
            future.cancel(false);
            return null;
        }
        final long waitMillis = inFlightWaitMillis;
        if (waitMillis <= 0L) {
            future.cancel(entry.interruptOnCancel());
            return null;
        }
        try {
            return future.get(waitMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException timedOut) {
            future.cancel(entry.interruptOnCancel());
            throw timedOut;
        }
    }

    @Override
    public void close() {
        for (int i = 0; i < submittedTasks.size(); i++) {
            submittedTasks.get(i).cancel(true);
        }
        submittedTasks.clear();
        for (final PreparedTask entry : prepared.values()) {
            entry.future().cancel(true);
        }
        prepared.clear();
        executor = null;
    }

    private static final class PointBudget {
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition released = lock.newCondition();
        private int available;

        PointBudget(final int maxPoints) {
            this.available = maxPoints;
        }

        void acquire(final int cost) throws InterruptedException {
            lock.lock();
            try {
                while (available < cost) {
                    released.await();
                }
                available -= cost;
            } finally {
                lock.unlock();
            }
        }

        void release(final int cost) {
            lock.lock();
            try {
                available += cost;
                released.signalAll();
            } finally {
                lock.unlock();
            }
        }
    }

    record Candidate(Object mesh, int pointCount, Revision revision) {}

    record Revision(int edges, int positions) {}

    private record BatchedItem(Candidate candidate, CompletableFuture<PreparedResult> future, AtomicBoolean started) {}

    record PreparedTask(
            Revision revision, Future<PreparedResult> future, AtomicBoolean started, boolean interruptOnCancel) {}

    record PreparedResult(
            boolean stale, boolean emptyContours, int[] cachedIndices, int[] uniqueEdgePairs, int triEdgeCallCount) {
        static final PreparedResult STALE = new PreparedResult(true, false, null, null, 0);
        static final PreparedResult EMPTY_CONTOURS = new PreparedResult(false, true, null, null, 0);
    }

    private record Host(
            ClassLoader loader,
            Object progress,
            MethodHandle newSolverHandle,
            Class<?> artMesh,
            Class<?> artPath,
            MethodHandle artMeshEditableMesh,
            MethodHandle brush,
            MethodHandle textureInput,
            MethodHandle pathEditableMesh,
            MethodHandle delaunay,
            MethodHandle edgeRevision,
            MethodHandle positionRevision,
            MethodHandle cachedRevision,
            MethodHandle pointCount,
            MethodHandle solverContext,
            MethodHandle solverSolve,
            MethodHandle contextSetPoints,
            MethodHandle contextAddEdge,
            MethodHandle contextSetContours,
            MethodHandle contextTriangles) {
        static Optional<Host> reviewed(final Class<?> meshOps) throws ReflectiveOperationException, IOException {
            final ClassLoader loader = meshOps.getClassLoader();
            final Path artifact = CodeSources.pathOf(meshOps.getProtectionDomain());
            if (loader == null
                    || artifact == null
                    || !ReviewedHostArtifacts.isReviewed(HostArtifactDigest.cached(artifact))) {
                return Optional.empty();
            }
            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final Class<?> mesh = type(loader, TextureAtlasMeshSolverTransformer.MESH);
            final Method apply = findApplyMethod(meshOps, mesh);
            if (apply == null) return Optional.empty();
            final Class<?> progressType = apply.getParameterTypes()[PROGRESS_PARAMETER_INDEX];
            final Object progressProvider =
                    HostHandleBinder.publicField(progressType, PROGRESS_DEFAULT).get(null);
            final Object progress = HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(progressProvider.getClass(), DEFAULT_PROGRESS_METHOD),
                    progressProvider);
            final Class<?> solverBase = type(
                    loader, TextureAtlasMeshSolverTransformer.TRIANGULATION + OptimizationCommonHostNames.SOLVER_BASE);
            final Class<?> solverClass =
                    type(loader, TextureAtlasMeshSolverTransformer.TRIANGULATION + DELAUNAY_SOLVER_SUFFIX);
            final Method solverContext = HostHandleBinder.publicMethod(solverBase, SOLVER_CONTEXT_METHOD);
            final Class<?> ctxClass = solverContext.getReturnType();
            final Class<?> artMesh = loader.loadClass(ART_MESH);
            final Class<?> artPath = loader.loadClass(ART_PATH);
            final Class<?> brushClass =
                    HostHandleBinder.publicMethod(artPath, BRUSH_METHOD).getReturnType();
            final Method textureInputMethod = HostHandleBinder.publicMethod(brushClass, TEXTURE_INPUT_METHOD);
            final Method pathEditableMesh =
                    HostHandleBinder.publicMethod(textureInputMethod.getReturnType(), EDITABLE_MESH_METHOD);
            final MethodType objToObj = MethodType.methodType(Object.class, Object.class);
            final MethodType objToInt = MethodType.methodType(int.class, Object.class);
            final MethodType objListToVoid = MethodType.methodType(void.class, Object.class, List.class);
            return Optional.of(new Host(
                    loader,
                    progress,
                    lookup.unreflectConstructor(HostHandleBinder.publicConstructor(solverClass))
                            .asType(MethodType.methodType(Object.class)),
                    artMesh,
                    artPath,
                    lookup.unreflect(HostHandleBinder.publicMethod(artMesh, EDITABLE_MESH_METHOD))
                            .asType(objToObj),
                    lookup.unreflect(HostHandleBinder.publicMethod(artPath, BRUSH_METHOD))
                            .asType(objToObj),
                    lookup.unreflect(textureInputMethod).asType(objToObj),
                    lookup.unreflect(pathEditableMesh).asType(objToObj),
                    lookup.unreflect(HostHandleBinder.publicMethod(mesh, DELAUNAY_METHOD))
                            .asType(MethodType.methodType(boolean.class, Object.class)),
                    lookup.unreflect(HostHandleBinder.publicMethod(mesh, EDGE_REVISION_METHOD))
                            .asType(objToInt),
                    lookup.unreflect(HostHandleBinder.publicMethod(mesh, POSITION_REVISION_METHOD))
                            .asType(objToInt),
                    lookup.unreflect(HostHandleBinder.publicMethod(mesh, CACHED_REVISION_METHOD))
                            .asType(objToInt),
                    lookup.unreflect(HostHandleBinder.publicMethod(mesh, POINT_COUNT_METHOD))
                            .asType(objToInt),
                    lookup.unreflect(solverContext).asType(objToObj),
                    lookup.unreflect(HostHandleBinder.publicMethod(solverBase, SOLVER_SOLVE_METHOD, progressType))
                            .asType(MethodType.methodType(void.class, Object.class, Object.class)),
                    lookup.unreflect(HostHandleBinder.publicMethod(ctxClass, CONTEXT_SET_POINTS_METHOD, List.class))
                            .asType(objListToVoid),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    ctxClass, CONTEXT_ADD_EDGE_METHOD, int.class, int.class))
                            .asType(MethodType.methodType(void.class, Object.class, int.class, int.class)),
                    lookup.unreflect(HostHandleBinder.publicMethod(ctxClass, CONTEXT_SET_CONTOURS_METHOD, List.class))
                            .asType(objListToVoid),
                    lookup.unreflect(HostHandleBinder.publicMethod(ctxClass, CONTEXT_TRIANGLES_METHOD))
                            .asType(MethodType.methodType(int[][].class, Object.class))));
        }

        private static Method findApplyMethod(final Class<?> meshOps, final Class<?> mesh) {
            Method matched = null;
            for (final Method candidate : meshOps.getDeclaredMethods()) {
                final int modifiers = candidate.getModifiers();
                if (!Modifier.isPublic(modifiers)
                        || Modifier.isStatic(modifiers)
                        || !APPLY_METHOD.equals(candidate.getName())
                        || candidate.getReturnType() != void.class) {
                    continue;
                }
                final Class<?>[] params = candidate.getParameterTypes();
                if (params.length != APPLY_PARAMETER_COUNT
                        || params[0] != mesh
                        || params[1] != List.class
                        || params[2] != boolean.class
                        || params[PROGRESS_PARAMETER_INDEX].isPrimitive()
                        || !params[PROGRESS_PARAMETER_INDEX].getName().startsWith(PROGRESS_PACKAGE_PREFIX)) {
                    continue;
                }
                if (matched != null) return null;
                matched = candidate;
            }
            return matched;
        }

        Object newSolver() throws Throwable {
            return newSolverHandle.invokeExact();
        }

        Object findMesh(final Object source) throws Throwable {
            if (artMesh.isInstance(source)) {
                return artMeshEditableMesh.invokeExact(source);
            }
            if (artPath.isInstance(source)) {
                final Object brushObj = brush.invokeExact(source);
                if (brushObj == null) return null;
                final Object inputObj = textureInput.invokeExact(brushObj);
                if (inputObj == null) return null;
                return pathEditableMesh.invokeExact(inputObj);
            }
            return null;
        }

        boolean needsDelaunayTriangulation(final Object mesh) throws Throwable {
            return (boolean) delaunay.invokeExact(mesh)
                    && (int) edgeRevision.invokeExact(mesh) != (int) cachedRevision.invokeExact(mesh);
        }

        Revision revision(final Object mesh) throws Throwable {
            return new Revision((int) edgeRevision.invokeExact(mesh), (int) positionRevision.invokeExact(mesh));
        }

        private static Class<?> type(final ClassLoader loader, final String internalName)
                throws ClassNotFoundException {
            return loader.loadClass(internalName.replace('/', '.'));
        }
    }
}
