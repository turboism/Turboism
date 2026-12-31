package dev.turboism.validation.modelupdate;

import dev.turboism.validation.shared.reflect.ProbeReflect;
import java.awt.Component;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Validation-only GL call attribution. Forwards every native call exactly once;
 * does not cache, omit, reorder or add OpenGL commands. Reflection/timing overhead
 * makes this a diagnostic, never an uninstrumented performance result.
 * Attach/detach and collection boundaries must run on the task drawable's EDT.
 */
final class GlSubmissionProbe implements InvocationHandler, AutoCloseable {
    private static final class Metric {
        long calls, nanos, maximum, bytes, exceptions, nonzeroErrors;
        long redundant, redundantNanos;

        void clear() {
            calls = nanos = maximum = bytes = exceptions = nonzeroErrors = 0L;
            redundant = redundantNanos = 0L;
        }
    }

    private static final class CallSite {
        final Metric metric;
        final int category;
        final int track; // GlRedundancyTracker kind, or -1
        final int invalidate; // GlRedundancyTracker invalidation mask

        CallSite(Metric metric, int category, int track, int invalidate) {
            this.metric = metric;
            this.category = category;
            this.track = track;
            this.invalidate = invalidate;
        }
    }

    private final Object downstream;
    private final Object pipeline;
    private final String apiName;
    private final UploadPayloadObserver payloads;
    private final Method contextGetter;
    private final Map<String, Metric> metrics = new TreeMap<>();
    private final Map<Method, CallSite> methods = new LinkedHashMap<>();
    private static final String[] UPLOAD_TARGET_NAMES = {"ARRAY_BUFFER", "ELEMENT_ARRAY_BUFFER", "OTHER"};
    private final Metric[] uploadTargets = {new Metric(), new Metric(), new Metric()};
    private final Metric[] duplicateUploadTargets = {new Metric(), new Metric(), new Metric()};
    // Opt-in per-category delegate-time partition. Null keeps the call path
    // identical to the pre-attribution probe: no lookup, counter or timestamp
    // beyond the existing per-method accounting is added when disabled.
    private final Metric[] categories;
    // Fixed bound for the opt-in top-methods ranking emitted at report time.
    private static final int TOP_METHOD_LIMIT = 10;
    // Opt-in redundant-state observation. Null keeps the call path identical to
    // the pre-redundancy probe; no lookup, state table or context read exists.
    private final GlRedundancyTracker redundancy;
    private long observerNanos;
    private volatile boolean collecting;
    private Component drawable;
    private Method getGl, setGl;

    GlSubmissionProbe(Class<?> api, Object downstream) {
        if (!api.isInterface() || !api.isInstance(downstream)) {
            throw new IllegalArgumentException("GL delegate does not implement the selected API");
        }
        this.downstream = downstream;
        this.apiName = api.getName();
        boolean observePayloads = Boolean.getBoolean("turboism.validation.modelUpdateUploadPayloads");
        boolean redundant = Boolean.getBoolean("turboism.validation.modelUpdateGlRedundancy");
        payloads = observePayloads ? new UploadPayloadObserver() : null;
        redundancy = redundant ? new GlRedundancyTracker(() -> readContext()) : null;
        Method getContext = null;
        if (observePayloads || redundant) {
            try {
                getContext = ProbeReflect.publicMethod(api, "getContext");
            } catch (NoSuchMethodException absent) {
                throw new IllegalArgumentException(
                        "payload/redundancy observation requires the public GL context accessor", absent);
            }
        }
        contextGetter = getContext;
        boolean attribute = Boolean.getBoolean("turboism.validation.modelUpdateGlCallCategories");
        categories = attribute ? new Metric[GlCallCategory.values().length] : null;
        if (categories != null) {
            for (int index = 0; index < categories.length; index++) categories[index] = new Metric();
        }
        for (Method method : ProbeReflect.publicMethods(api)) {
            if (method.getName().startsWith("gl")) {
                int spec = redundant ? GlRedundancyTracker.classify(method) : 0;
                methods.put(
                        method,
                        new CallSite(
                                metrics.computeIfAbsent(method.getName(), key -> new Metric()),
                                categories == null
                                        ? -1
                                        : GlCallCategory.of(method.getName()).ordinal(),
                                GlRedundancyTracker.kindOf(spec),
                                GlRedundancyTracker.maskOf(spec)));
            }
        }
        pipeline = Proxy.newProxyInstance(api.getClassLoader(), new Class<?>[] {api}, this);
    }

    private static final Object[] NO_ARGS = new Object[0];

    private Object readContext() {
        try {
            return ProbeReflect.invoke(contextGetter, downstream, NO_ARGS);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("GL context read failed", failure);
        }
    }

    static GlSubmissionProbe attach(Component drawable) throws Exception {
        ClassLoader loader = drawable.getClass().getClassLoader();
        Class<?> autoDrawable = ProbeReflect.loadClass("com.jogamp.opengl.GLAutoDrawable", false, loader);
        Class<?> gl = ProbeReflect.loadClass("com.jogamp.opengl.GL", false, loader);
        // GL4bc has 2926 inherited methods and exceeds the JDK Proxy method-size
        // limit. The verified renderer obtains GL3 (942 methods), which also covers
        // its GL2ES2 calls and GLJPanel's GL2ES3 view. Do not use only GL2ES3: the
        // renderer's getGL3() would escape that decorator and miss its submissions.
        Class<?> api = ProbeReflect.loadClass("com.jogamp.opengl.GL3", false, loader);
        Method get = ProbeReflect.publicMethod(autoDrawable, "getGL");
        Method set = ProbeReflect.publicMethod(autoDrawable, "setGL", gl);
        Object original = ProbeReflect.invoke(get, drawable);
        GlSubmissionProbe probe = new GlSubmissionProbe(api, original);
        probe.drawable = drawable;
        probe.getGl = get;
        probe.setGl = set;
        try {
            ProbeReflect.invoke(set, drawable, probe.pipeline);
            if (ProbeReflect.invoke(get, drawable) != probe.pipeline) {
                throw new IllegalStateException("GL decorator was not installed");
            }
            return probe;
        } catch (Throwable failure) {
            if (ProbeReflect.invoke(get, drawable) == probe.pipeline) ProbeReflect.invoke(set, drawable, original);
            throw failure;
        }
    }

    Object wrapped() {
        return pipeline;
    }

    @Override
    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
        if (method.getDeclaringClass() == Object.class) {
            return switch (method.getName()) {
                case "equals" -> proxy == args[0];
                case "hashCode" -> System.identityHashCode(proxy);
                case "toString" ->
                    "TurboismValidationGlAttribution[" + downstream.getClass().getName() + "]";
                default -> ProbeReflect.invoke(method, downstream, args);
            };
        }
        boolean active = collecting;
        // With categories enabled this timestamp bounds the wrapper bookkeeping
        // interval; the delegate interval itself is unchanged.
        long entered = active && categories != null ? System.nanoTime() : 0L;
        CallSite site = active ? methods.get(method) : null;
        Metric metric = site == null ? null : site.metric;
        Metric uploadMetric =
                metric != null && method.getName().equals("glBufferSubData") ? uploadTargets[uploadTarget(args)] : null;
        boolean identicalPayload = false;
        if (metric != null && payloads != null && observesBufferState(method.getName())) {
            try {
                identicalPayload =
                        payloads.before(ProbeReflect.invoke(contextGetter, downstream), method.getName(), args);
            } catch (Throwable observationFailure) {
                payloads.observerFailure();
            }
        }
        // Redundant-state evaluation reads only the call arguments and the
        // recorded state table; it never suppresses or alters the delegate call.
        boolean redundant = false;
        if (metric != null && redundancy != null && site.track >= 0) {
            redundant = redundancy.evaluate(site.track, args);
        }
        // Exclude the diagnostic payload scan from the native-delegate timer.
        long started = metric == null ? 0L : System.nanoTime();
        long returnedAt = 0L;
        try {
            Object result = ProbeReflect.invoke(method, downstream, args);
            if (metric != null) returnedAt = System.nanoTime();
            if (metric != null) {
                if (method.getName().equals("glBufferSubData") && args != null && args.length > 2) {
                    long bytes = ((Number) args[2]).longValue();
                    metric.bytes += bytes;
                    uploadMetric.bytes += bytes;
                } else if (method.getName().equals("glBufferData") && args != null && args.length > 1) {
                    metric.bytes += ((Number) args[1]).longValue();
                } else if (method.getName().equals("glGetError")
                        && result instanceof Number value
                        && value.intValue() != 0) {
                    metric.nonzeroErrors++;
                    if (payloads != null) payloads.nativeFailure();
                }
                if (identicalPayload) {
                    long bytes = ((Number) args[2]).longValue();
                    long nanos = returnedAt - started;
                    payloads.completed(true, bytes, nanos);
                    Metric duplicate = duplicateUploadTargets[uploadTarget(args)];
                    duplicate.calls++;
                    duplicate.bytes += bytes;
                    duplicate.nanos += nanos;
                    duplicate.maximum = Math.max(duplicate.maximum, nanos);
                }
            }
            // JOGL's GL view accessors must keep calls in this decorator. Root/context
            // access remains the downstream implementation's original behavior.
            if (result == downstream
                    && method.getName().startsWith("getGL")
                    && method.getReturnType().isInstance(proxy)) return proxy;
            return result;
        } catch (InvocationTargetException failure) {
            if (metric != null) {
                metric.exceptions++;
                if (uploadMetric != null) uploadMetric.exceptions++;
                if (payloads != null) payloads.nativeFailure();
            }
            throw failure.getCause();
        } finally {
            if (metric != null) {
                long completedAt = returnedAt == 0L ? System.nanoTime() : returnedAt;
                long elapsed = completedAt - started;
                metric.calls++;
                metric.nanos += elapsed;
                metric.maximum = Math.max(metric.maximum, elapsed);
                if (uploadMetric != null) {
                    // Same delegate interval, not another timer or a second native call.
                    uploadMetric.calls++;
                    uploadMetric.nanos += elapsed;
                    uploadMetric.maximum = Math.max(uploadMetric.maximum, elapsed);
                }
                if (categories != null) {
                    // Same delegate interval again: categories partition the
                    // per-method totals and never measure an extra call.
                    Metric category = categories[site.category];
                    category.calls++;
                    category.nanos += elapsed;
                    category.maximum = Math.max(category.maximum, elapsed);
                    // Wrapper bookkeeping outside the native delegate interval.
                    // Includes the payload-scan section when that observer is
                    // also enabled; it is never subtracted from delegate time.
                    observerNanos += (started - entered) + (System.nanoTime() - completedAt);
                }
                if (redundancy != null && (site.track >= 0 || site.invalidate != 0)) {
                    redundancy.apply(site.track, site.invalidate, args, returnedAt != 0L);
                    if (redundant && returnedAt != 0L) {
                        metric.redundant++;
                        metric.redundantNanos += elapsed;
                    }
                }
            }
        }
    }

    private static int uploadTarget(Object[] args) {
        if (args == null || args.length == 0 || !(args[0] instanceof Number target)) return 2;
        return switch (target.intValue()) {
            case 34962 -> 0;
            case 34963 -> 1;
            default -> 2;
        };
    }

    private static boolean observesBufferState(String name) {
        return name.startsWith("glBindBuffer")
                || name.startsWith("glBuffer")
                || name.startsWith("glBindVertexArray")
                || name.startsWith("glDeleteVertexArrays")
                || name.startsWith("glVertexArrayElementBuffer")
                || name.startsWith("glDeleteBuffers")
                || name.startsWith("glNamedBuffer")
                || name.startsWith("glMap")
                || name.startsWith("glUnmap")
                || name.startsWith("glFlushMapped")
                || name.startsWith("glCopyBuffer")
                || name.startsWith("glCopyNamedBuffer")
                || name.startsWith("glClearBufferData")
                || name.startsWith("glClearBufferSubData")
                || name.startsWith("glClearNamedBuffer")
                || name.startsWith("glInvalidateBuffer");
    }

    void start() {
        metrics.values().forEach(Metric::clear);
        for (Metric metric : uploadTargets) metric.clear();
        for (Metric metric : duplicateUploadTargets) metric.clear();
        if (categories != null) for (Metric metric : categories) metric.clear();
        observerNanos = 0L;
        // State learned outside a collection window is invisible to the probe;
        // every window therefore starts with all entries unknown.
        if (redundancy != null) redundancy.invalidateAll();
        if (payloads != null) payloads.start();
        collecting = true;
    }

    void stop() {
        collecting = false;
        if (payloads != null) payloads.stop();
    }

    String report() {
        StringBuilder out = new StringBuilder("glCalls.instrumented=true\n")
                .append("glCalls.api=")
                .append(apiName)
                .append('\n')
                .append("glCalls.delegate=")
                .append(downstream.getClass().getName())
                .append('\n')
                .append("glUploads.meaning=partition-of-glBufferSubData-not-additional-time\n")
                .append("glDuplicateUploads.meaning=subset-with-identical-client-data-not-safe-to-omit\n");
        metrics.forEach((name, metric) -> appendMetric(out, "glCalls." + name + ".", metric));
        for (int index = 0; index < uploadTargets.length; index++) {
            appendMetric(out, "glUploads." + UPLOAD_TARGET_NAMES[index] + ".", uploadTargets[index]);
            appendMetric(out, "glDuplicateUploads." + UPLOAD_TARGET_NAMES[index] + ".", duplicateUploadTargets[index]);
        }
        out.append("glCategories.enabled=").append(categories != null).append('\n');
        if (categories != null) {
            out.append("glCategories.meaning=partition-of-glCalls-delegate-time-not-additional-time\n")
                    .append("glCategories.observerMeaning=wrapper-bookkeeping-outside-delegate-intervals"
                            + "-includes-payload-scan-when-enabled\n");
            long observedCalls = 0L, observedNanos = 0L;
            for (GlCallCategory category : GlCallCategory.values()) {
                Metric metric = categories[category.ordinal()];
                observedCalls += metric.calls;
                observedNanos += metric.nanos;
                out.append("glCategories.")
                        .append(category.reportKey())
                        .append(".calls=")
                        .append(metric.calls)
                        .append('\n')
                        .append("glCategories.")
                        .append(category.reportKey())
                        .append(".nanos=")
                        .append(metric.nanos)
                        .append('\n')
                        .append("glCategories.")
                        .append(category.reportKey())
                        .append(".maxNanos=")
                        .append(metric.maximum)
                        .append('\n');
            }
            out.append("glCategories.observedCalls=")
                    .append(observedCalls)
                    .append('\n')
                    .append("glCategories.observedNanos=")
                    .append(observedNanos)
                    .append('\n')
                    .append("glCategories.observerNanos=")
                    .append(observerNanos)
                    .append('\n');
            // Report-time ranking over the existing per-method metrics; the
            // GL call path still performs no sorting or allocation.
            out.append("glCategories.topMethods.bound=")
                    .append(TOP_METHOD_LIMIT)
                    .append('\n')
                    .append("glCategories.topMethods.meaning=ranking-of-existing-glCalls-delegate-nanos-"
                            + "not-additional-time\n");
            List<Map.Entry<String, Metric>> ranked = new ArrayList<>(metrics.entrySet());
            ranked.removeIf(entry -> entry.getValue().calls == 0);
            ranked.sort(Comparator.<Map.Entry<String, Metric>>comparingLong(entry -> entry.getValue().nanos)
                    .reversed()
                    .thenComparing(Map.Entry::getKey));
            for (int rank = 0; rank < Math.min(TOP_METHOD_LIMIT, ranked.size()); rank++) {
                Map.Entry<String, Metric> entry = ranked.get(rank);
                String prefix = "glCategories.top." + (rank + 1) + ".";
                out.append(prefix)
                        .append("method=")
                        .append(entry.getKey())
                        .append('\n')
                        .append(prefix)
                        .append("calls=")
                        .append(entry.getValue().calls)
                        .append('\n')
                        .append(prefix)
                        .append("nanos=")
                        .append(entry.getValue().nanos)
                        .append('\n');
            }
        }
        out.append("glRedundancy.enabled=").append(redundancy != null).append('\n');
        if (redundancy != null) {
            // Upper bound only: entries are per-context, conservative and never
            // suppress a call. Uniform writes aggregate under uniformRedundant.
            out.append("glRedundancy.meaning=state-calls-identical-to-last-recorded-write-"
                            + "conservative-upper-bound-no-call-suppressed\n")
                    .append("glRedundancy.uniformRedundant.meaning=all-glUniform-and-glProgramUniform-"
                            + "writes-keyed-by-program-location-value\n");
            long trackedCalls = 0L, redundantCalls = 0L, redundantNanos = 0L;
            long uniformCalls = 0L, uniformRedundant = 0L, uniformNanos = 0L;
            java.util.Set<String> emitted = new java.util.HashSet<>();
            for (Map.Entry<Method, CallSite> entry : methods.entrySet()) {
                CallSite site = entry.getValue();
                if (site.track < 0 || site.metric.calls == 0) continue;
                String name = entry.getKey().getName();
                if (GlRedundancyTracker.uniformKind(site.track)) {
                    uniformCalls += site.metric.calls;
                    uniformRedundant += site.metric.redundant;
                    uniformNanos += site.metric.redundantNanos;
                } else if (emitted.add(name)) {
                    String prefix = "glRedundancy." + name + ".";
                    out.append(prefix)
                            .append("calls=")
                            .append(site.metric.calls)
                            .append('\n')
                            .append(prefix)
                            .append("redundant=")
                            .append(site.metric.redundant)
                            .append('\n')
                            .append(prefix)
                            .append("redundantNanos=")
                            .append(site.metric.redundantNanos)
                            .append('\n');
                }
                trackedCalls += site.metric.calls;
                redundantCalls += site.metric.redundant;
                redundantNanos += site.metric.redundantNanos;
            }
            out.append("glRedundancy.uniformRedundant.calls=")
                    .append(uniformCalls)
                    .append('\n')
                    .append("glRedundancy.uniformRedundant.redundant=")
                    .append(uniformRedundant)
                    .append('\n')
                    .append("glRedundancy.uniformRedundant.redundantNanos=")
                    .append(uniformNanos)
                    .append('\n')
                    .append("glRedundancy.calls=")
                    .append(trackedCalls)
                    .append('\n')
                    .append("glRedundancy.redundant=")
                    .append(redundantCalls)
                    .append('\n')
                    .append("glRedundancy.redundantNanos=")
                    .append(redundantNanos)
                    .append('\n')
                    .append("glRedundancy.invalidations=")
                    .append(redundancy.invalidations())
                    .append('\n');
        }
        if (payloads != null) out.append(payloads.report());
        return out.toString();
    }

    private static void appendMetric(StringBuilder out, String prefix, Metric metric) {
        if (metric.calls == 0) return;
        out.append(prefix)
                .append("calls=")
                .append(metric.calls)
                .append('\n')
                .append(prefix)
                .append("nanos=")
                .append(metric.nanos)
                .append('\n')
                .append(prefix)
                .append("maxNanos=")
                .append(metric.maximum)
                .append('\n')
                .append(prefix)
                .append("bytes=")
                .append(metric.bytes)
                .append('\n')
                .append(prefix)
                .append("exceptions=")
                .append(metric.exceptions)
                .append('\n')
                .append(prefix)
                .append("nonzeroErrors=")
                .append(metric.nonzeroErrors)
                .append('\n');
    }

    void requireValid() {
        if (payloads != null && payloads.failed()) throw new IllegalStateException("payload observation failed");
        long calls = metrics.values().stream().mapToLong(value -> value.calls).sum();
        long errors = metrics.values().stream()
                .mapToLong(value -> value.exceptions + value.nonzeroErrors)
                .sum();
        long uploads = callsOf("glBufferData") + callsOf("glBufferSubData");
        long draws = callsOf("glDrawElements") + callsOf("glDrawArrays");
        long readbacks = callsOf("glReadPixels");
        // This probe is scoped to the known heavy-model GLJPanel workload. Observing
        // only the panel's readback or setup queries does not prove we wrapped the
        // renderer's cached GL3 view. Missing any family invalidates attribution.
        if (calls == 0 || errors != 0 || uploads == 0 || draws == 0 || readbacks == 0) {
            throw new IllegalStateException("GL attribution: calls=" + calls + " errors=" + errors + " uploads="
                    + uploads + " draws=" + draws + " readbacks=" + readbacks);
        }
        if (categories != null) {
            long categorized = 0L;
            for (Metric category : categories) categorized += category.calls;
            if (categorized != calls) {
                throw new IllegalStateException(
                        "GL category partition incomplete: calls=" + calls + " categorized=" + categorized);
            }
        }
        for (Metric metric : metrics.values()) {
            if (metric.redundant > metric.calls || metric.redundantNanos > metric.nanos) {
                throw new IllegalStateException("GL redundancy counters exceed call totals");
            }
        }
    }

    private long callsOf(String name) {
        Metric metric = metrics.get(name);
        return metric == null ? 0L : metric.calls;
    }

    @Override
    public void close() throws Exception {
        stop();
        if (drawable == null) return;
        Object current = ProbeReflect.invoke(getGl, drawable);
        if (current != pipeline) throw new IllegalStateException("GL pipeline ownership changed; not overwriting");
        setGl.invoke(drawable, downstream);
        if (ProbeReflect.invoke(getGl, drawable) != downstream)
            throw new IllegalStateException("GL pipeline restoration failed");
        drawable = null;
    }
}
