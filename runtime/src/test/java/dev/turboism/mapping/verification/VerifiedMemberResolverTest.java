package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.contract.HostArtifactFingerprint;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticSelectorResult;
import dev.turboism.mapping.verification.contract.StaticVerificationRecord;
import dev.turboism.mapping.verification.contract.StaticVerificationReport;
import dev.turboism.mapping.verification.contract.StaticVerificationStatus;
import dev.turboism.mapping.verification.fixture.PackagePrivateConstructorHost;
import dev.turboism.mapping.verification.fixture.PackagePrivateMethodHost;
import dev.turboism.mapping.verification.fixture.PackagePrivateMethodOnlyHost;
import dev.turboism.mapping.verification.fixture.PackagePrivateZeroCallbackHost;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedAccessPlan;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class VerifiedMemberResolverTest {
    @Test
    void resolvesTheDescriptorExactOverloadWhenReturnTypesDiffer() {
        // Real Cubism 5.2.03 ToolMode_MeshEdit_Manual declares two zero-argument getToolPanel()
        // contracts that differ only in return type: the covariant method and the compiler bridge
        // that preserves the supertype contract. Name plus parameter types are therefore not a
        // complete identity, and resolution must select by the full descriptor.
        final String owner = internalName(SyntheticCovariantHost.class);
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.method(
                                "fixture.overload.panel",
                                owner,
                                "getToolPanel",
                                "()Ldev/turboism/mapping/verification/VerifiedMemberResolverTest$SyntheticToolPanel;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.overload.widget",
                                owner,
                                "getToolPanel",
                                "()Ldev/turboism/mapping/verification/VerifiedMemberResolverTest$SyntheticWidget;",
                                StaticSelector.ACCESS_PUBLIC)),
                SyntheticCovariantHost.class.getClassLoader());
        final SyntheticCovariantHost target = new SyntheticCovariantHost();
        final SyntheticToolPanel panel = SyntheticCovariantHost.PANEL;

        assertSame(panel, resolver.invoke("fixture.overload.panel", target));
        assertSame(panel, resolver.invoke("fixture.overload.widget", target));
        assertSame(panel, resolver.bind("fixture.overload.panel").invoke(target));
        assertSame(panel, resolver.bind("fixture.overload.widget").invoke(target));

        final VerifiedMemberResolver unsatisfiable = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.overload.missing", owner, "getToolPanel", "()I", StaticSelector.ACCESS_PUBLIC)),
                SyntheticCovariantHost.class.getClassLoader());
        assertThrows(VerifiedAccessException.class, () -> unsatisfiable.invoke("fixture.overload.missing", target));
        assertThrows(VerifiedAccessException.class, () -> unsatisfiable.bind("fixture.overload.missing"));
    }

    /** Supertype contract that the covariant override must keep satisfying. */
    public interface SyntheticWidget {}

    /** Covariant return type of the overriding method. */
    public static final class SyntheticToolPanel implements SyntheticWidget {}

    /** Supertype declaration that forces the compiler to emit a bridge method. */
    public interface SyntheticWidgetSource {
        SyntheticWidget getToolPanel();
    }

    /** Host whose zero-argument method exists twice at runtime with different return types. */
    public static final class SyntheticCovariantHost implements SyntheticWidgetSource {
        static final SyntheticToolPanel PANEL = new SyntheticToolPanel();

        @Override
        public SyntheticToolPanel getToolPanel() {
            return PANEL;
        }
    }

    @Test
    void failedRuntimeDependencyDisablesOnlyCapabilitiesThatRequireIt() {
        final var capabilities = java.util.Set.of("fixture.read", "fixture.write");
        final var conditions =
                java.util.Map.of("fixture.read", List.of("structure"), "fixture.write", List.of("hook:fixture-hook"));
        final var selectors = List.of(StaticSelector.classSelector("fixture.class", internalName(SyntheticHost.class)));
        final var loader = SyntheticHost.class.getClassLoader();
        for (final var resolver : List.of(
                TestVerifiedResolvers.create("5.3.02", "fixture", capabilities, conditions, selectors, loader),
                TestVerifiedResolvers.createCompatible(
                        "5.3.02", "5.3.99", "fixture", capabilities, conditions, selectors, loader))) {
            assertTrue(resolver.authorizesFeature("fixture", "fixture.write", java.util.Set.of("fixture.class")));
            resolver.deferCapabilitiesRequiringHook("fixture-hook");
            assertFalse(resolver.authorizesFeature("fixture", "fixture.write", java.util.Set.of("fixture.class")));
            assertTrue(resolver.authorizesFeature("fixture", "fixture.read", java.util.Set.of("fixture.class")));
            resolver.completeHookBinding("another-hook");
            assertFalse(resolver.authorizesFeature("fixture", "fixture.write", java.util.Set.of("fixture.class")));
            resolver.completeHookBinding("fixture-hook");
            assertTrue(resolver.authorizesFeature("fixture", "fixture.write", java.util.Set.of("fixture.class")));
            resolver.deferCapabilitiesRequiringHook("fixture-hook");
            assertEquals(java.util.Set.of("fixture.write"), resolver.disableCapabilitiesRequiringHook("fixture-hook"));
            resolver.completeHookBinding("fixture-hook");
            assertFalse(resolver.authorizesFeature("fixture", "fixture.write", java.util.Set.of("fixture.class")));
            assertTrue(resolver.authorizesFeature("fixture", "fixture.read", java.util.Set.of("fixture.class")));
            assertFalse(resolver.authorizes("fixture", capabilities, java.util.Set.of("fixture.class")));
            assertEquals(java.util.Set.of("fixture.write"), resolver.disabledCapabilities());
            assertEquals(java.util.Set.of(), resolver.disableCapabilitiesRequiringHook("another-hook"));
            assertThrows(
                    UnsupportedOperationException.class,
                    () -> resolver.disabledCapabilities().clear());
        }
    }

    @Test
    void exposesOnlyTheAttestedDefiningClassloader() {
        ClassLoader loader = SyntheticHost.class.getClassLoader();
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.classSelector("fixture.host-class", internalName(SyntheticHost.class))), loader);

        assertEquals(loader, resolver.hostClassLoader());
    }

    @Test
    void invokesOnlyExactVerifiedStaticAndInstanceMethods() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.staticMethod(
                                "fixture.static-value",
                                internalName(SyntheticHost.class),
                                "staticValue",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.instance-value",
                                internalName(SyntheticHost.class),
                                "instanceValue",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());

        assertEquals("static", resolver.invokeStatic("fixture.static-value"));
        assertEquals("instance", resolver.invoke("fixture.instance-value", new SyntheticHost()));
        assertThrows(VerifiedAccessException.class, () -> resolver.invokeStatic("fixture.unverified"));
    }

    private static final int ALLOCATION_WARMUP_ITERATIONS = 10_000;
    private static final int ALLOCATION_MEASURE_ITERATIONS = 1_000;
    private static final int ALLOCATION_MEASUREMENT_ROUNDS = 10;
    private static final long MAX_RESOLUTION_METADATA_ALLOCATED_BYTES = 256L * 1_000L;
    private static final long MAX_CONSTRUCT_ALLOCATED_BYTES = 48L * 1_000L;
    private static volatile Object allocationSink;

    @Test
    void repeatedVerifiedInvocationDoesNotAllocateResolutionMetadata() {
        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        final var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);
        final var resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.instance-value",
                        internalName(SyntheticHost.class),
                        "instanceValue",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());
        final var target = new SyntheticHost();
        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            allocationSink = resolver.invoke("fixture.instance-value", target);
        }
        final long thread = Thread.currentThread().getId();
        allocations.getThreadAllocatedBytes(thread);
        long minBytes = Long.MAX_VALUE;
        for (int round = 0; round < ALLOCATION_MEASUREMENT_ROUNDS; round++) {
            final long before = allocations.getThreadAllocatedBytes(thread);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                allocationSink = resolver.invoke("fixture.instance-value", target);
            }
            minBytes = Math.min(minBytes, allocations.getThreadAllocatedBytes(thread) - before);
            if (minBytes == 0L) {
                break;
            }
        }
        final long bytes = minBytes;
        assertEquals("instance", allocationSink);
        assertTrue(
                bytes <= MAX_RESOLUTION_METADATA_ALLOCATED_BYTES,
                "resolution metadata allocated on the hot path: " + bytes);
        assertThrows(VerifiedAccessException.class, () -> resolver.invoke("fixture.instance-value", new Object()));
        assertThrows(VerifiedAccessException.class, () -> resolver.invokeStatic("fixture.instance-value"));
        assertThrows(VerifiedAccessException.class, () -> resolver.invoke("fixture.missing", target));
        assertEquals("instance", resolver.invoke("fixture.instance-value", target));
    }

    @Test
    void invokesExactVerifiedPublicMethodsDeclaredByPackagePrivateHostTypes() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.package-private-owner-method",
                        internalName(PackagePrivateMethodHost.type()),
                        "value",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());

        assertEquals(
                "package-private-owner",
                resolver.invoke("fixture.package-private-owner-method", PackagePrivateMethodHost.create()));
    }

    @Test
    void classifiesCallTimeArgumentErrorsAsResolutionAndHostNpeAsInvocation() {
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.staticMethod(
                                "fixture.echo",
                                internalName(SyntheticHost.class),
                                "echo",
                                "(I)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.null-failure",
                                internalName(SyntheticHost.class),
                                "nullFailure",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());
        final SyntheticHost target = new SyntheticHost();

        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> resolver.invokeStatic("fixture.echo"))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> resolver.invokeStatic("fixture.echo", "bad"))
                        .failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> resolver.invokeStatic("fixture.echo", (Object) null))
                        .failureKind());

        assertEquals("int:7", resolver.invokeStatic("fixture.echo", 7));
        assertEquals("int:7", resolver.invokeStatic("fixture.echo", (byte) 7));

        final var failure =
                assertThrows(VerifiedAccessException.class, () -> resolver.invoke("fixture.null-failure", target));
        assertEquals(VerifiedAccessException.FailureKind.INVOCATION, failure.failureKind());
        assertEquals(VerifiedAccessException.HostFailureCategory.NULL_POINTER, failure.hostFailureCategory());
        assertEquals(null, failure.getCause());
    }

    @Test
    void neverOpensPackagePrivateMethodsFromAnotherPackage() {
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.package-private-method",
                        internalName(PackagePrivateMethodOnlyHost.class),
                        "hidden",
                        "()Ljava/lang/String;")),
                SyntheticHost.class.getClassLoader());

        final var failure = assertThrows(
                VerifiedAccessException.class,
                () -> resolver.invoke("fixture.package-private-method", PackagePrivateMethodOnlyHost.create()));

        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, failure.failureKind());
        assertEquals(null, failure.getCause());
    }

    @Test
    void readsOnlyExactVerifiedPublicStaticFields() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.field(
                        "fixture.static-field",
                        internalName(SyntheticHost.class),
                        "STATIC_VALUE",
                        "Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC)),
                SyntheticHost.class.getClassLoader());

        assertEquals("field", resolver.readStaticField("fixture.static-field"));
        assertThrows(VerifiedAccessException.class, () -> resolver.readStaticField("fixture.unverified"));
    }

    @Test
    void readsOnlyExactVerifiedPrivateInstanceFields() {
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.field(
                        "fixture.instance-field", internalName(SyntheticHost.class), "value", "Ljava/lang/String;", 0)),
                SyntheticHost.class.getClassLoader());

        assertEquals("instance", resolver.readField("fixture.instance-field", new SyntheticHost()));
        assertThrows(VerifiedAccessException.class, () -> resolver.readField("fixture.instance-field", new Object()));
    }

    @Test
    void writesVerifiedMutableFieldsWithCachedSetterAndPrimitiveWidening() {
        final String owner = internalName(MutableFieldHost.class);
        final int writableForbidden = StaticSelector.ACCESS_STATIC | java.lang.reflect.Modifier.FINAL;
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        new StaticSelector(
                                "fixture.mutable.label",
                                "fixture.mutable.label",
                                StaticSelector.Kind.FIELD,
                                owner,
                                "label",
                                "Ljava/lang/String;",
                                0,
                                writableForbidden),
                        new StaticSelector(
                                "fixture.mutable.count",
                                "fixture.mutable.count",
                                StaticSelector.Kind.FIELD,
                                owner,
                                "count",
                                "J",
                                0,
                                writableForbidden),
                        StaticSelector.field("fixture.readonly.label", owner, "label", "Ljava/lang/String;", 0)),
                MutableFieldHost.class.getClassLoader());
        final MutableFieldHost host = new MutableFieldHost();

        resolver.writeField("fixture.mutable.label", host, "updated");
        resolver.writeField("fixture.mutable.label", host, "cached-second");
        resolver.writeField("fixture.mutable.count", host, 42);
        resolver.writeField("fixture.mutable.count", host, 99L);

        assertEquals("cached-second", resolver.readField("fixture.mutable.label", host));
        assertEquals(99L, resolver.readField("fixture.mutable.count", host));
        assertThrows(
                VerifiedAccessException.class, () -> resolver.writeField("fixture.mutable.label", new Object(), "bad"));
        assertThrows(
                VerifiedAccessException.class, () -> resolver.writeField("fixture.readonly.label", host, "blocked"));
    }

    static final class MutableFieldHost {
        private String label = "initial";
        private long count;
    }

    @Test
    void constructsOnlyExactVerifiedConstructors() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.constructor(
                        "fixture.constructor",
                        internalName(SyntheticHost.class),
                        "(Ljava/lang/String;)V",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());

        SyntheticHost host = (SyntheticHost) resolver.construct("fixture.constructor", "constructed");

        assertEquals("constructed", host.instanceValue());
        assertThrows(VerifiedAccessException.class, () -> resolver.construct("fixture.unverified"));
    }

    @Test
    void constructsExactVerifiedPackagePrivateHostConstructors() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.constructor(
                        "fixture.package-private-constructor",
                        internalName(PackagePrivateConstructorHost.class),
                        "(Ljava/lang/String;)V",
                        0)),
                SyntheticHost.class.getClassLoader());

        PackagePrivateConstructorHost host = (PackagePrivateConstructorHost)
                resolver.construct("fixture.package-private-constructor", "constructed");

        assertEquals("constructed", host.value());
    }

    @Test
    void doesNotOpenUnverifiedPrivateHostConstructors() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.constructor(
                        "fixture.private-constructor", internalName(PrivateConstructorHost.class), "()V", 0)),
                SyntheticHost.class.getClassLoader());

        assertThrows(VerifiedAccessException.class, () -> resolver.construct("fixture.private-constructor"));
    }

    @Test
    void createsOnlyExactVerifiedSingleAbstractMethodHostProxies() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.classSelector("fixture.callback", internalName(SyntheticCallback.class)),
                        StaticSelector.classSelector("fixture.not-interface", internalName(SyntheticHost.class)),
                        StaticSelector.classSelector("fixture.not-sam", internalName(NotSingleAbstractMethod.class))),
                SyntheticHost.class.getClassLoader());
        AtomicReference<Object> argument = new AtomicReference<>();

        SyntheticCallback callback = (SyntheticCallback) resolver.createFunctionalProxy("fixture.callback", value -> {
            argument.set(value);
            return "handled";
        });

        assertEquals("handled", callback.apply("event"));
        assertEquals("event", argument.get());
        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.createFunctionalProxy("fixture.not-interface", ignored -> null));
        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.createFunctionalProxy("fixture.not-sam", ignored -> null));
    }

    @Test
    void createsCallbackProxyOnlyFromAnExactVerifiedMethodParameter() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.staticMethod(
                        "fixture.callback-consumer",
                        internalName(SyntheticHost.class),
                        "callCallback",
                        "(L" + internalName(SyntheticZeroCallback.class) + ";)Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());
        AtomicReference<Object> argument = new AtomicReference<>("not-called");

        SyntheticZeroCallback callback = (SyntheticZeroCallback)
                resolver.createFunctionalArgumentProxy("fixture.callback-consumer", 0, value -> {
                    argument.set(value);
                    return "handled";
                });

        assertEquals("handled", SyntheticHost.callCallback(callback));
        assertEquals(null, argument.get());
        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.createFunctionalArgumentProxy("fixture.callback-consumer", 1, ignored -> null));
        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.createFunctionalArgumentProxy("fixture.unverified", 0, ignored -> null));
    }

    @Test
    void createsCallbackProxyOnlyFromAnExactVerifiedConstructorParameter() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.constructor(
                        "fixture.callback-constructor",
                        internalName(SyntheticConstructorConsumer.class),
                        "(L" + internalName(SyntheticZeroCallback.class) + ";)V",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());
        AtomicReference<Object> argument = new AtomicReference<>("not-called");

        SyntheticZeroCallback callback = (SyntheticZeroCallback)
                resolver.createFunctionalConstructorArgumentProxy("fixture.callback-constructor", 0, value -> {
                    argument.set(value);
                    return "handled";
                });
        SyntheticConstructorConsumer consumer =
                (SyntheticConstructorConsumer) resolver.construct("fixture.callback-constructor", callback);

        assertEquals("handled", consumer.invoke());
        assertEquals(null, argument.get());
        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.createFunctionalConstructorArgumentProxy(
                        "fixture.callback-constructor", 1, ignored -> null));
        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.createFunctionalConstructorArgumentProxy("fixture.unverified", 0, ignored -> null));
    }

    @Test
    void checksInstancesOnlyAgainstExactVerifiedClassAliases() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.classSelector("fixture.host-class", internalName(SyntheticHost.class))),
                SyntheticHost.class.getClassLoader());

        assertTrue(resolver.isInstance("fixture.host-class", new SyntheticHost()));
        assertFalse(resolver.isInstance("fixture.host-class", new Object()));
        assertFalse(resolver.isInstance("fixture.host-class", null));
        assertThrows(
                VerifiedAccessException.class, () -> resolver.isInstance("fixture.unverified", new SyntheticHost()));
    }

    @Test
    void rejectsMethodAliasForInstanceCheck() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.instance-value",
                        internalName(SyntheticHost.class),
                        "instanceValue",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());

        assertThrows(
                VerifiedAccessException.class,
                () -> resolver.isInstance("fixture.instance-value", new SyntheticHost()));
    }

    @Test
    void sanitizesHostExceptions() {
        VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.failure",
                        internalName(SyntheticHost.class),
                        "fail",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)),
                SyntheticHost.class.getClassLoader());

        VerifiedAccessException failure = assertThrows(
                VerifiedAccessException.class, () -> resolver.invoke("fixture.failure", new SyntheticHost()));

        assertEquals("fixture.failure", failure.alias());
        assertFalse(failure.getMessage().contains("private-host-detail"));
        assertEquals(VerifiedAccessException.HostFailureCategory.ILLEGAL_STATE, failure.hostFailureCategory());
        assertEquals(null, failure.getCause());
    }

    @Test
    void preservesOnlyBoundedFailureCategoriesFromMethodAndConstructor() {
        final var resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.method(
                                "fixture.nested-failure",
                                internalName(FailingHost.class),
                                "fail",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.failed-constructor",
                                internalName(FailingHost.class),
                                "(Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC)),
                FailingHost.class.getClassLoader());
        final var methodFailure = assertThrows(
                VerifiedAccessException.class, () -> resolver.invoke("fixture.nested-failure", new FailingHost()));
        final var constructorFailure = assertThrows(
                VerifiedAccessException.class,
                () -> resolver.construct("fixture.failed-constructor", "private-host-detail"));
        assertEquals(VerifiedAccessException.HostFailureCategory.OUT_OF_MEMORY, methodFailure.hostFailureCategory());
        assertEquals(VerifiedAccessException.HostFailureCategory.IO, constructorFailure.hostFailureCategory());
        for (final var failure : List.of(methodFailure, constructorFailure)) {
            assertEquals(null, failure.getCause());
            assertEquals(0, failure.getSuppressed().length);
            assertFalse(failure.toString().contains("private-host-detail"));
            assertFalse(failure.toString().contains(FailingHost.class.getName()));
        }
    }

    @Test
    void unknownCyclicAndOverlongCausesRemainUnknown() {
        final var cycle = new RuntimeException("private-host-detail");
        final var nested = new IllegalStateException(cycle);
        cycle.initCause(nested);
        Throwable overlong = new OutOfMemoryError("private-host-detail");
        for (int i = 0; i < 20; i++) overlong = new IllegalStateException(overlong);
        for (final var cause : List.of(cycle, overlong, new AssertionError("private-host-detail"))) {
            final var failure = VerifiedAccessException.invocationFailure("fixture.failure", "safe", cause);
            assertEquals(VerifiedAccessException.HostFailureCategory.UNKNOWN, failure.hostFailureCategory());
            assertEquals(null, failure.getCause());
        }
    }

    public static final class FailingHost {
        public FailingHost() {}

        public FailingHost(final String detail) {
            throw new IllegalStateException(new java.io.IOException(detail));
        }

        public void fail() {
            throw new IllegalStateException(new OutOfMemoryError("private-host-detail"));
        }
    }

    private static VerifiedAccessPlan plan(final StaticSelector... selectors) {
        HostArtifactFingerprint fingerprint = new HostArtifactFingerprint("5.3.02", 1, "a".repeat(64));
        StaticVerificationRecord record = new StaticVerificationRecord(
                "fixture.static",
                "adapter.project-workspace.readonly",
                List.of("cubism.project.read"),
                java.util.Map.of("cubism.project.read", java.util.List.of("structure")),
                "5.3.02",
                "cubism-5.3.02",
                fingerprint,
                "docs/migration/verification/static/fixture.json",
                "runtime-adapter",
                "test",
                Instant.parse("2026-07-10T00:00:00Z"),
                "Fail closed.",
                List.of(selectors));
        StaticVerificationReport report = new StaticVerificationReport(
                fingerprint,
                fingerprint,
                true,
                List.of(selectors).stream()
                        .map(selector -> new StaticSelectorResult(
                                selector, StaticVerificationStatus.VERIFIED_STATIC, "verified"))
                        .toList());
        return VerifiedAccessPlan.from(record, report);
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public interface SyntheticCallback {
        Object apply(Object value);
    }

    public interface SyntheticZeroCallback {
        Object apply();
    }

    public interface NotSingleAbstractMethod {
        Object first(Object value);

        Object second(Object value);
    }

    public static final class PrivateConstructorHost {
        private PrivateConstructorHost() {}
    }

    public static final class SyntheticConstructorConsumer {
        private final SyntheticZeroCallback callback;

        public SyntheticConstructorConsumer(final SyntheticZeroCallback callback) {
            this.callback = callback;
        }

        public Object invoke() {
            return callback.apply();
        }
    }

    public static final class SyntheticHost {
        public static final String STATIC_VALUE = "field";
        private final String value;

        public SyntheticHost() {
            this("instance");
        }

        public SyntheticHost(final String value) {
            this.value = value;
        }

        public static String staticValue() {
            return "static";
        }

        public static String echo(final int value) {
            return "int:" + value;
        }

        public static Object callCallback(final SyntheticZeroCallback callback) {
            return callback.apply();
        }

        public String instanceValue() {
            return value;
        }

        public void nullFailure() {
            throw new NullPointerException("private-host-detail");
        }

        public String fail() {
            throw new IllegalStateException("private-host-detail");
        }
    }

    public static final class ThrowingMethodHost {
        static final OutOfMemoryError OOM = new OutOfMemoryError("synthetic OOM in method");
        static final ThreadDeath DEATH = new ThreadDeath();
        static final IllegalStateException ORDINARY = new IllegalStateException("ordinary method exception");

        public void throwOom() {
            throw OOM;
        }

        public void throwDeath() {
            throw DEATH;
        }

        public void throwOrdinary() {
            throw ORDINARY;
        }
    }

    public static final class ThrowingConstructorHost {
        static final OutOfMemoryError OOM = new OutOfMemoryError("synthetic OOM in constructor");
        static final ThreadDeath DEATH = new ThreadDeath();
        static final IllegalStateException ORDINARY = new IllegalStateException("ordinary constructor exception");

        public ThrowingConstructorHost(final String kind) {
            if ("oom".equals(kind)) throw OOM;
            if ("death".equals(kind)) throw DEATH;
            throw ORDINARY;
        }
    }

    @Test
    void methodFatalErrorPropagatesSameInstanceWhileOrdinaryExceptionSurfacesAsSafeAccessFailure() {
        final String owner = internalName(ThrowingMethodHost.class);
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.method(
                                "fixture.method.oom", owner, "throwOom", "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.method.death", owner, "throwDeath", "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.method.ordinary",
                                owner,
                                "throwOrdinary",
                                "()V",
                                StaticSelector.ACCESS_PUBLIC)),
                ThrowingMethodHost.class.getClassLoader());
        final ThrowingMethodHost target = new ThrowingMethodHost();

        assertSame(
                ThrowingMethodHost.OOM,
                assertThrows(OutOfMemoryError.class, () -> resolver.invoke("fixture.method.oom", target)));
        assertSame(
                ThrowingMethodHost.DEATH,
                assertThrows(ThreadDeath.class, () -> resolver.invoke("fixture.method.death", target)));

        final VerifiedAccessException safe =
                assertThrows(VerifiedAccessException.class, () -> resolver.invoke("fixture.method.ordinary", target));
        assertEquals("Verified host method execution failed safely.", safe.getMessage());
        assertNull(safe.getCause(), "Sanitized exception must have null cause");
        assertEquals(0, safe.getSuppressed().length);
        assertFalse(safe.getMessage().contains("ordinary method exception"));
        assertEquals(VerifiedAccessException.HostFailureCategory.ILLEGAL_STATE, safe.hostFailureCategory());
    }

    @Test
    void constructorFatalErrorPropagatesSameInstanceWhileOrdinaryExceptionSurfacesAsSafeAccessFailure() {
        final String owner = internalName(ThrowingConstructorHost.class);
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.constructor(
                        "fixture.ctor.throw", owner, "(Ljava/lang/String;)V", StaticSelector.ACCESS_PUBLIC)),
                ThrowingConstructorHost.class.getClassLoader());

        assertSame(
                ThrowingConstructorHost.OOM,
                assertThrows(OutOfMemoryError.class, () -> resolver.construct("fixture.ctor.throw", "oom")));
        assertSame(
                ThrowingConstructorHost.DEATH,
                assertThrows(ThreadDeath.class, () -> resolver.construct("fixture.ctor.throw", "death")));

        final VerifiedAccessException safe =
                assertThrows(VerifiedAccessException.class, () -> resolver.construct("fixture.ctor.throw", "ordinary"));
        assertEquals("Verified host constructor execution failed safely.", safe.getMessage());
        assertNull(safe.getCause(), "Sanitized exception must have null cause");
        assertEquals(0, safe.getSuppressed().length);
        assertFalse(safe.getMessage().contains("ordinary constructor exception"));
        assertEquals(VerifiedAccessException.HostFailureCategory.ILLEGAL_STATE, safe.hostFailureCategory());
    }

    /** Synthetic 1-arg callback interface for verifying callback metadata caching. */
    public interface SyntheticUnaryCallback {
        String apply(String value);
    }

    /** Synthetic 2-arg callback interface for verifying callback metadata caching. */
    public interface SyntheticBinaryCallback {
        String combine(String left, String right);
    }

    @Test
    void createCallbackProxyCachesAttestationAndSamMetadataPerTypeAndArity() throws Exception {
        final String callbackName = SyntheticUnaryCallback.class.getName();
        final String resourcePath = callbackName.replace('.', '/') + ".class";
        final byte[] callbackBytes;
        try (var stream = SyntheticUnaryCallback.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertTrue(stream != null, "Expected class bytes for " + callbackName);
            callbackBytes = stream.readAllBytes();
        }

        final java.util.concurrent.atomic.AtomicInteger callbackLoads = new java.util.concurrent.atomic.AtomicInteger();
        final ClassLoader countingLoader = new ClassLoader(SyntheticUnaryCallback.class.getClassLoader()) {
            private Class<?> defined;

            @Override
            protected synchronized Class<?> loadClass(final String name, final boolean resolve)
                    throws ClassNotFoundException {
                if (callbackName.equals(name)) {
                    callbackLoads.incrementAndGet();
                    if (defined == null) {
                        defined = defineClass(name, callbackBytes, 0, callbackBytes.length);
                    }
                    if (resolve) {
                        resolveClass(defined);
                    }
                    return defined;
                }
                return super.loadClass(name, resolve);
            }
        };

        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.classSelector("fixture.unary", callbackName.replace('.', '/'))), countingLoader);

        final Object firstProxy = resolver.createFunctionalProxy("fixture.unary", arg -> "first:" + arg);
        final int loadsAfterFirst = callbackLoads.get();
        assertTrue(loadsAfterFirst >= 1, "First createFunctionalProxy should resolve and attest interface");

        final Object secondProxy = resolver.createFunctionalProxy("fixture.unary", arg -> "second:" + arg);
        assertEquals(
                loadsAfterFirst,
                callbackLoads.get(),
                "Repeated createFunctionalProxy calls must reuse cached callback metadata without re-attesting");
        assertSame(firstProxy.getClass(), secondProxy.getClass());

        final java.lang.reflect.Method applyMethod = firstProxy.getClass().getMethod("apply", String.class);
        assertEquals("first:a", applyMethod.invoke(firstProxy, "a"));
        assertEquals("second:b", applyMethod.invoke(secondProxy, "b"));
    }

    @Test
    void isExactInstanceMatchesWithoutLoadingHostClassAndEnforcesClassLoaderAttestation() throws Exception {
        final String hostName = SyntheticHost.class.getName();
        final String resourcePath = hostName.replace('.', '/') + ".class";
        final byte[] hostBytes;
        try (var stream = SyntheticHost.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertTrue(stream != null, "Expected class bytes for " + hostName);
            hostBytes = stream.readAllBytes();
        }

        final String unloadedName = "dev.turboism.mapping.verification.NeverLoadedCandidateHost";
        final java.util.Set<String> loadedNames = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final ClassLoader trackingLoader = new ClassLoader(SyntheticHost.class.getClassLoader()) {
            private Class<?> defined;

            Class<?> predefineHost() {
                if (defined == null) {
                    defined = defineClass(hostName, hostBytes, 0, hostBytes.length);
                }
                return defined;
            }

            @Override
            protected synchronized Class<?> loadClass(final String name, final boolean resolve)
                    throws ClassNotFoundException {
                loadedNames.add(name);
                if (hostName.equals(name)) {
                    final Class<?> type = predefineHost();
                    if (resolve) {
                        resolveClass(type);
                    }
                    return type;
                }
                return super.loadClass(name, resolve);
            }
        };

        final Class<?> hostType =
                trackingLoader.getClass().getDeclaredMethod("predefineHost").invoke(trackingLoader)
                                instanceof Class<?> c
                        ? c
                        : null;
        assertTrue(hostType != null);
        final Object hostInstance = hostType.getDeclaredConstructor().newInstance();
        loadedNames.clear();

        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.classSelector("fixture.host", hostName.replace('.', '/')),
                        StaticSelector.classSelector("fixture.unloaded", unloadedName.replace('.', '/'))),
                trackingLoader);

        assertTrue(resolver.isExactInstance("fixture.host", hostInstance));
        assertFalse(resolver.isExactInstance("fixture.unloaded", hostInstance));
        assertFalse(resolver.isExactInstance("fixture.host", new SyntheticHost()));
        assertFalse(resolver.isExactInstance("fixture.host", null));
        assertTrue(loadedNames.isEmpty(), "isExactInstance must not load any host classes: " + loadedNames);
        assertThrows(VerifiedAccessException.class, () -> resolver.isExactInstance("fixture.unverified", hostInstance));
    }

    @Test
    void multipleAliasesForSameOwnerClassResolveOwnerClassOnlyOnce() throws Exception {
        final String hostName = SyntheticHost.class.getName();
        final String resourcePath = hostName.replace('.', '/') + ".class";
        final byte[] hostBytes;
        try (var stream = SyntheticHost.class.getClassLoader().getResourceAsStream(resourcePath)) {
            assertTrue(stream != null, "Expected class bytes for " + hostName);
            hostBytes = stream.readAllBytes();
        }

        final java.util.concurrent.atomic.AtomicInteger hostLoads = new java.util.concurrent.atomic.AtomicInteger();
        final ClassLoader countingLoader = new ClassLoader(SyntheticHost.class.getClassLoader()) {
            private Class<?> defined;

            @Override
            protected synchronized Class<?> loadClass(final String name, final boolean resolve)
                    throws ClassNotFoundException {
                if (hostName.equals(name)) {
                    hostLoads.incrementAndGet();
                    if (defined == null) {
                        defined = defineClass(name, hostBytes, 0, hostBytes.length);
                    }
                    if (resolve) {
                        resolveClass(defined);
                    }
                    return defined;
                }
                return super.loadClass(name, resolve);
            }
        };

        final String owner = hostName.replace('.', '/');
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.classSelector("fixture.host.class", owner),
                        StaticSelector.staticMethod(
                                "fixture.host.static-value",
                                owner,
                                "staticValue",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.host.instance-value",
                                owner,
                                "instanceValue",
                                "()Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC)),
                countingLoader);

        assertEquals("static", resolver.invokeStatic("fixture.host.static-value"));
        assertEquals(1, hostLoads.get(), "First alias should load owner class once");

        final Object hostInstance =
                countingLoader.loadClass(hostName).getDeclaredConstructor().newInstance();
        final int loadsAfterInstantiation = hostLoads.get();
        assertEquals("instance", resolver.invoke("fixture.host.instance-value", hostInstance));
        assertTrue(resolver.isInstance("fixture.host.class", hostInstance));
        assertEquals(
                loadsAfterInstantiation,
                hostLoads.get(),
                "Additional aliases sharing ownerInternalName must reuse cached owner Class<?> without reloading");
    }

    @Test
    void authorizesFeatureRejectsNullArgumentsAndNullAliasElements() {
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.classSelector("fixture.host", internalName(SyntheticHost.class))),
                SyntheticHost.class.getClassLoader());
        final java.util.Set<String> setWithNull = java.util.Collections.singleton(null);

        assertThrows(
                NullPointerException.class,
                () -> resolver.authorizesFeature(null, "cubism.project.read", java.util.Set.of("fixture.host")));
        assertThrows(
                NullPointerException.class,
                () -> resolver.authorizesFeature(
                        "adapter.project-workspace.readonly", null, java.util.Set.of("fixture.host")));
        assertThrows(
                NullPointerException.class,
                () -> resolver.authorizesFeature("adapter.project-workspace.readonly", "cubism.project.read", null));
        assertThrows(
                NullPointerException.class,
                () -> resolver.authorizesFeature(
                        "adapter.project-workspace.readonly", "cubism.project.read", setWithNull));
    }

    /** Abstract host used to verify constructor binding fails closed on abstract types. */
    public abstract static class AbstractHost {
        protected AbstractHost() {}
    }

    /** Multi-arity host exercising 0..5-arg methods and constructors. */
    public static final class MultiArityHost {
        final String summary;
        final Object rawArg;

        public MultiArityHost() {
            this.summary = "c0";
            this.rawArg = null;
        }

        public MultiArityHost(final String a) {
            this.summary = "c1:" + a;
            this.rawArg = a;
        }

        public MultiArityHost(final Object rawArg) {
            this.summary = "cObj";
            this.rawArg = rawArg;
        }

        public MultiArityHost(final Object[] arrayArg) {
            this.summary = "cArr";
            this.rawArg = arrayArg;
        }

        public MultiArityHost(final String a, final String b) {
            this.summary = "c2:" + a + "," + b;
            this.rawArg = null;
        }

        public MultiArityHost(final String a, final String b, final String c) {
            this.summary = "c3:" + a + "," + b + "," + c;
            this.rawArg = null;
        }

        public MultiArityHost(final String a, final String b, final String c, final String d) {
            this.summary = "c4:" + a + "," + b + "," + c + "," + d;
            this.rawArg = null;
        }

        public MultiArityHost(final String a, final String b, final String c, final String d, final String e) {
            this.summary = "c5:" + a + "," + b + "," + c + "," + d + "," + e;
            this.rawArg = null;
        }

        public static String s0() {
            return "s0";
        }

        public static String s2(final String a, final String b) {
            return "s2:" + a + "," + b;
        }

        public static Object sObj(final Object value) {
            return value;
        }

        public static String s4(final String a, final String b, final String c, final String d) {
            return "ok";
        }

        public static String s5(final String a, final String b, final String c, final String d, final String e) {
            return "ok5";
        }

        public String i0() {
            return "i0";
        }

        public String i2(final String a, final String b) {
            return "i2:" + a + "," + b;
        }

        public Object iObj(final Object value) {
            return value;
        }

        public String i4(final String a, final String b, final String c, final String d) {
            return "ok";
        }

        public String i5(final String a, final String b, final String c, final String d, final String e) {
            return "ok5";
        }
    }

    @Test
    void fixedArityInvokeInvokeStaticAndConstructSupportZeroThroughFiveArgsAndRejectAbstractClass() {
        final String owner = internalName(MultiArityHost.class);
        final String abstractOwner = internalName(AbstractHost.class);
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.constructor("fixture.c0", owner, "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c1", owner, "(Ljava/lang/String;)V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c2",
                                owner,
                                "(Ljava/lang/String;Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c3",
                                owner,
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c4",
                                owner,
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c5",
                                owner,
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor("fixture.abstract", abstractOwner, "()V", 0),
                        StaticSelector.staticMethod(
                                "fixture.s4",
                                owner,
                                "s4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.s5",
                                owner,
                                "s5",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.i4",
                                owner,
                                "i4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.i5",
                                owner,
                                "i5",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC)),
                MultiArityHost.class.getClassLoader());

        assertEquals("c0", ((MultiArityHost) resolver.construct("fixture.c0")).summary);
        assertEquals("c1:a", ((MultiArityHost) resolver.construct("fixture.c1", "a")).summary);
        assertEquals("c2:a,b", ((MultiArityHost) resolver.construct("fixture.c2", "a", "b")).summary);
        assertEquals("c3:a,b,c", ((MultiArityHost) resolver.construct("fixture.c3", "a", "b", "c")).summary);
        assertEquals("c4:a,b,c,d", ((MultiArityHost) resolver.construct("fixture.c4", "a", "b", "c", "d")).summary);
        assertEquals(
                "c5:a,b,c,d,e", ((MultiArityHost) resolver.construct("fixture.c5", "a", "b", "c", "d", "e")).summary);
        assertEquals(
                "c4:a,b,c,d",
                ((MultiArityHost) resolver.construct("fixture.c4", new Object[] {"a", "b", "c", "d"})).summary);

        final MultiArityHost target = new MultiArityHost();
        assertEquals("ok", resolver.invokeStatic("fixture.s4", "a", "b", "c", "d"));
        assertEquals("ok5", resolver.invokeStatic("fixture.s5", "a", "b", "c", "d", "e"));
        assertEquals("ok", resolver.invoke("fixture.i4", target, "a", "b", "c", "d"));
        assertEquals("ok5", resolver.invoke("fixture.i5", target, "a", "b", "c", "d", "e"));

        final VerifiedAccessException abstractFailure =
                assertThrows(VerifiedAccessException.class, () -> resolver.construct("fixture.abstract"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, abstractFailure.failureKind());
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> resolver.construct("fixture.c4", "a", "b"))
                        .failureKind());
    }

    @Test
    void fixedArityResolverInvokeStaticConstructAndFunctionalArgumentStayAllocationFreeAfterWarmup() {
        final var bean = java.lang.management.ManagementFactory.getThreadMXBean();
        org.junit.jupiter.api.Assumptions.assumeTrue(bean instanceof com.sun.management.ThreadMXBean);
        final var allocations = (com.sun.management.ThreadMXBean) bean;
        org.junit.jupiter.api.Assumptions.assumeTrue(allocations.isThreadAllocatedMemorySupported());
        allocations.setThreadAllocatedMemoryEnabled(true);

        final String owner = internalName(MultiArityHost.class);
        final String hostOwner = internalName(SyntheticHost.class);
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.constructor("fixture.c0", owner, "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.s4",
                                owner,
                                "s4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.i4",
                                owner,
                                "i4",
                                "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.callback-consumer",
                                hostOwner,
                                "callCallback",
                                "(L" + internalName(SyntheticZeroCallback.class) + ";)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC)),
                MultiArityHost.class.getClassLoader());

        final MultiArityHost target = new MultiArityHost();
        final SyntheticZeroCallback zeroCallback = () -> "ok";
        for (int i = 0; i < ALLOCATION_WARMUP_ITERATIONS; i++) {
            allocationSink = resolver.invoke("fixture.i4", target, "a", "b", "c", "d");
            allocationSink = resolver.invokeStatic("fixture.s4", "a", "b", "c", "d");
            allocationSink = resolver.invokeFunctionalArgument("fixture.callback-consumer", 0, zeroCallback);
            allocationSink = resolver.construct("fixture.c0");
        }

        final long threadId = Thread.currentThread().getId();
        allocations.getThreadAllocatedBytes(threadId);
        long minInvokeBytes = Long.MAX_VALUE;
        for (int round = 0; round < ALLOCATION_MEASUREMENT_ROUNDS; round++) {
            final long beforeInvoke = allocations.getThreadAllocatedBytes(threadId);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                allocationSink = resolver.invoke("fixture.i4", target, "a", "b", "c", "d");
                allocationSink = resolver.invokeStatic("fixture.s4", "a", "b", "c", "d");
                allocationSink = resolver.invokeFunctionalArgument("fixture.callback-consumer", 0, zeroCallback);
            }
            minInvokeBytes = Math.min(minInvokeBytes, allocations.getThreadAllocatedBytes(threadId) - beforeInvoke);
            if (minInvokeBytes == 0L) {
                break;
            }
        }
        final long invokeBytes = minInvokeBytes;
        assertEquals("ok", allocationSink);
        assertEquals(0L, invokeBytes, "Fixed-arity invoke/invokeStatic/invokeFunctionalArgument must allocate 0 bytes");

        long minConstructBytes = Long.MAX_VALUE;
        for (int round = 0; round < ALLOCATION_MEASUREMENT_ROUNDS; round++) {
            final long beforeConstruct = allocations.getThreadAllocatedBytes(threadId);
            for (int i = 0; i < ALLOCATION_MEASURE_ITERATIONS; i++) {
                allocationSink = resolver.construct("fixture.c0");
            }
            minConstructBytes =
                    Math.min(minConstructBytes, allocations.getThreadAllocatedBytes(threadId) - beforeConstruct);
        }
        final long constructBytes = minConstructBytes;
        assertTrue(
                constructBytes <= MAX_CONSTRUCT_ALLOCATED_BYTES,
                "Cached MethodHandle construct should only allocate the target instance, got: " + constructBytes);
    }

    @Test
    void resolverInvokeAndConstructPreserveNullVarargsTypedArraysAndSingleObjectArrayArguments() {
        final String owner = internalName(MultiArityHost.class);
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(
                        StaticSelector.constructor("fixture.c0", owner, "()V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c1", owner, "(Ljava/lang/String;)V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.cObj", owner, "(Ljava/lang/Object;)V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.cArr", owner, "([Ljava/lang/Object;)V", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.constructor(
                                "fixture.c2",
                                owner,
                                "(Ljava/lang/String;Ljava/lang/String;)V",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.s0", owner, "s0", "()Ljava/lang/String;", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.s2",
                                owner,
                                "s2",
                                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.staticMethod(
                                "fixture.sObj",
                                owner,
                                "sObj",
                                "(Ljava/lang/Object;)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.i0", owner, "i0", "()Ljava/lang/String;", StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.i2",
                                owner,
                                "i2",
                                "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
                                StaticSelector.ACCESS_PUBLIC),
                        StaticSelector.method(
                                "fixture.iObj",
                                owner,
                                "iObj",
                                "(Ljava/lang/Object;)Ljava/lang/Object;",
                                StaticSelector.ACCESS_PUBLIC)),
                MultiArityHost.class.getClassLoader());

        final MultiArityHost target = new MultiArityHost();
        final Object[] arrayArg = new Object[] {"x", "y"};
        final Object boxedArrayArg = arrayArg;
        final Object[] nestedArrayArg = new Object[] {new Object[] {"nested"}};
        final String[] typedArgs = new String[] {"a", "b"};

        // (Object[]) null preserves null -> NO_ARGUMENTS semantics for 0-arg calls.
        assertEquals("s0", resolver.invokeStatic("fixture.s0", (Object[]) null));
        assertEquals("i0", resolver.invoke("fixture.i0", target, (Object[]) null));
        assertEquals("c0", ((MultiArityHost) resolver.construct("fixture.c0", (Object[]) null)).summary);
        assertEquals(
                VerifiedAccessException.FailureKind.RESOLUTION,
                assertThrows(VerifiedAccessException.class, () -> resolver.construct("fixture.c1", (Object[]) null))
                        .failureKind());

        // (Object) null passes a single null argument via the fixed 1-arg overload.
        assertNull(resolver.invokeStatic("fixture.sObj", (Object) null));
        assertNull(resolver.invoke("fixture.iObj", target, (Object) null));
        final MultiArityHost nullConstructed = (MultiArityHost) resolver.construct("fixture.cObj", (Object) null);
        assertEquals("cObj", nullConstructed.summary);
        assertNull(nullConstructed.rawArg);

        // Object[] passed as Object stays a single argument and is never unpacked.
        assertSame(arrayArg, resolver.invokeStatic("fixture.sObj", (Object) arrayArg));
        assertSame(arrayArg, resolver.invokeStatic("fixture.sObj", boxedArrayArg));
        assertSame(arrayArg, resolver.invoke("fixture.iObj", target, (Object) arrayArg));
        assertSame(arrayArg, resolver.invoke("fixture.iObj", target, boxedArrayArg));
        assertSame(arrayArg, ((MultiArityHost) resolver.construct("fixture.cObj", (Object) arrayArg)).rawArg);
        assertSame(arrayArg, ((MultiArityHost) resolver.construct("fixture.cObj", boxedArrayArg)).rawArg);
        assertSame(arrayArg, ((MultiArityHost) resolver.construct("fixture.cArr", (Object) arrayArg)).rawArg);
        assertSame(
                nestedArrayArg, ((MultiArityHost) resolver.construct("fixture.cArr", (Object) nestedArrayArg)).rawArg);
        assertSame(arrayArg, ((MultiArityHost) resolver.construct("fixture.cArr", new Object[] {arrayArg})).rawArg);

        // Typed arrays (String[]) unpack on the varargs path.
        assertEquals("s2:a,b", resolver.invokeStatic("fixture.s2", (Object[]) typedArgs));
        assertEquals("i2:a,b", resolver.invoke("fixture.i2", target, (Object[]) typedArgs));
        assertEquals("c2:a,b", ((MultiArityHost) resolver.construct("fixture.c2", (Object[]) typedArgs)).summary);
        assertSame(typedArgs, resolver.invokeStatic("fixture.sObj", (Object) typedArgs));
        assertSame(typedArgs, resolver.invoke("fixture.iObj", target, (Object) typedArgs));
    }

    @Test
    void invokeFunctionalArgumentOpensFreshMethodCopyWithoutMutatingCachedMethod() throws Exception {
        final String owner = internalName(PackagePrivateZeroCallbackHost.class);
        final String callbackInternal = internalName(PackagePrivateZeroCallbackHost.callbackType());
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.staticMethod(
                        "fixture.pkg-callback",
                        owner,
                        "invoke",
                        "(L" + callbackInternal + ";)Ljava/lang/Object;",
                        StaticSelector.ACCESS_PUBLIC)),
                PackagePrivateZeroCallbackHost.class.getClassLoader());
        final Object callback = PackagePrivateZeroCallbackHost.createCallback("from-package-private");

        assertEquals("from-package-private", resolver.invokeFunctionalArgument("fixture.pkg-callback", 0, callback));

        final var factoryField = VerifiedMemberResolver.class.getDeclaredField("proxyFactory");
        factoryField.setAccessible(true);
        final var factory = factoryField.get(resolver);
        final var cacheField = factory.getClass().getDeclaredField("unaryCallbackProxies");
        cacheField.setAccessible(true);
        final var cache = (java.util.Map<?, ?>) cacheField.get(factory);
        final Object metadata = cache.get(PackagePrivateZeroCallbackHost.callbackType());
        assertTrue(metadata != null, "Expected cached CallbackProxyMetadata for package-private callback");
        final var functionalMethodAccessor = metadata.getClass().getDeclaredMethod("functionalMethod");
        functionalMethodAccessor.setAccessible(true);
        final java.lang.reflect.Method cachedMethod =
                (java.lang.reflect.Method) functionalMethodAccessor.invoke(metadata);
        assertFalse(
                cachedMethod.canAccess(callback),
                "Cached functionalMethod in CallbackProxyMetadata must not have its accessibility mutated in place");
    }

    @Test
    void bindAndInvokeRejectParentNonBootstrapClassLoaderShadowing() {
        final ClassLoader childLoader = new ClassLoader(SyntheticHost.class.getClassLoader()) {};
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.shadowed.value",
                        internalName(SyntheticHost.class),
                        "instanceValue",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)),
                childLoader);

        final VerifiedAccessException bindFailure =
                assertThrows(VerifiedAccessException.class, () -> resolver.bind("fixture.shadowed.value"));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, bindFailure.failureKind());

        final SyntheticHost host = new SyntheticHost();
        final VerifiedAccessException invokeFailure =
                assertThrows(VerifiedAccessException.class, () -> resolver.invoke("fixture.shadowed.value", host));
        assertEquals(VerifiedAccessException.FailureKind.RESOLUTION, invokeFailure.failureKind());
    }

    @Test
    void bindAndInvokeAllowBootstrapJdkOwners() {
        final ClassLoader childLoader = new ClassLoader(SyntheticHost.class.getClassLoader()) {};
        final VerifiedMemberResolver resolver = new VerifiedMemberResolver(
                plan(StaticSelector.method(
                        "fixture.jdk.array-list.size",
                        "java/util/ArrayList",
                        "size",
                        "()I",
                        StaticSelector.ACCESS_PUBLIC)),
                childLoader);

        final java.util.ArrayList<String> list = new java.util.ArrayList<>();
        list.add("a");
        list.add("b");
        assertEquals(2, resolver.invoke("fixture.jdk.array-list.size", list));
        try (VerifiedMethodCallSite callSite = resolver.bind("fixture.jdk.array-list.size")) {
            assertEquals(2, callSite.invoke(list));
        }
    }
}
