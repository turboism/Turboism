package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.msgpack.MessagePackCodec;
import dev.turboism.sdk.config.ConfigRegistrationError;
import dev.turboism.sdk.config.ConfigRegistrationException;
import dev.turboism.sdk.config.ConfigSchemaValidationError;
import dev.turboism.sdk.config.ConfigSchemaValidationException;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.edit.EditCancelledException;
import dev.turboism.sdk.cubism.edit.EditSessionException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditException;
import dev.turboism.sdk.cubism.model.AnimationTimelineEditIssue;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPackingException;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginService;
import dev.turboism.sdk.plugin.PluginServiceUnavailableException;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Automated contract and unit tests verifying that every public {@code :sdk} {@link Throwable}
 * subclass with zero-arg domain accessors is encoded by
 * {@link GatewayStreamAndFutureManager#encodeExceptionFields(Throwable)} with matching Python
 * {@code snake_case} keys across synchronous RPC, asynchronous Future, and wire Throwable channels.
 */
final class GatewayExceptionFieldEncodingContractTest {

    private static final String OWNER_ID = "exec:exception-field-encoding-test";
    private static final String SDK_PACKAGE_PATH = "dev/turboism/sdk/";

    private static final Pattern CAMEL_1 = Pattern.compile("([A-Z]+)([A-Z][a-z])");
    private static final Pattern CAMEL_2 = Pattern.compile("([a-z0-9])([A-Z])");

    private static final Set<String> PYTHON_RESERVED = Set.of(
            "False",
            "None",
            "True",
            "and",
            "as",
            "assert",
            "async",
            "await",
            "break",
            "class",
            "cls",
            "continue",
            "def",
            "del",
            "elif",
            "else",
            "except",
            "finally",
            "for",
            "from",
            "global",
            "if",
            "import",
            "in",
            "is",
            "lambda",
            "nonlocal",
            "not",
            "or",
            "pass",
            "raise",
            "return",
            "self",
            "try",
            "while",
            "with",
            "yield");

    private static final Set<String> THROWABLE_ZERO_ARG_METHODS = collectThrowableZeroArgMethodNames();

    private static final Map<Class<? extends Throwable>, Supplier<? extends Throwable>> STRUCTURED_EXCEPTION_FACTORIES =
            buildStructuredExceptionFactories();

    private static Set<String> collectThrowableZeroArgMethodNames() {
        final Set<String> names = new HashSet<>();
        for (final Method method : Throwable.class.getMethods()) {
            if (method.getParameterCount() == 0) {
                names.add(method.getName());
            }
        }
        return Set.copyOf(names);
    }

    private static Map<Class<? extends Throwable>, Supplier<? extends Throwable>> buildStructuredExceptionFactories() {
        final Map<Class<? extends Throwable>, Supplier<? extends Throwable>> factories = new HashMap<>();
        factories.put(
                AnimationTimelineEditException.class,
                () -> new AnimationTimelineEditException(List.of(sampleTimelineEditIssue())));
        factories.put(
                ConfigRegistrationException.class,
                () -> new ConfigRegistrationException(ConfigRegistrationError.values()[0]));
        factories.put(
                ConfigSchemaValidationException.class,
                () -> new ConfigSchemaValidationException(ConfigSchemaValidationError.values()[0]));
        factories.put(
                CubismEditorApiUnavailableException.class,
                () -> new CubismEditorApiUnavailableException(
                        "dev.turboism.sdk.cubism.model.AnimationScene#retimeSelection()",
                        Optional.of("5.2.00"),
                        List.of("5.3.00")));
        factories.put(CubismServiceException.class, () -> new CubismServiceException("cubism.test", "service failed"));
        factories.put(EditSessionException.class, () -> new EditSessionException("cubism.edit.test", "edit failed"));
        factories.put(EditUnavailableException.class, () -> new EditUnavailableException("testOp"));
        factories.put(EditCancelledException.class, () -> new EditCancelledException(CancelSource.values()[0]));
        factories.put(
                EmptyVertexWeightsException.class,
                () -> new EmptyVertexWeightsException(17, "Vertex 17 has zero valid influences"));
        factories.put(
                ModelObjectOperationException.class,
                () -> new ModelObjectOperationException(ModelObjectOperationException.Code.CONFLICT, "conflict"));
        factories.put(
                PluginServiceUnavailableException.class,
                () -> new PluginServiceUnavailableException(
                        PluginServiceUnavailableException.class, PluginService.values()[0]));
        factories.put(
                TextureAtlasPackingException.class,
                () -> new TextureAtlasPackingException(
                        "tex-0", TextureAtlasPackingException.Reason.PAGE_BUDGET_EXHAUSTED));
        return Map.copyOf(factories);
    }

    private static AnimationTimelineEditIssue sampleTimelineEditIssue() {
        return new AnimationTimelineEditIssue(
                AnimationTimelineEditIssue.EditIssueCode.KEYFRAME_COLLISION,
                Optional.of("track-guid-1"),
                Optional.of("attr-guid-2"),
                OptionalInt.of(12),
                OptionalInt.of(24),
                "Target frame 24 already contains a keyframe");
    }

    private static PythonSdkGatewaySession newSession(
            final DisposableScope scope,
            final ObjectHandleRegistry handles,
            final PythonSdkGatewaySession.CallbackSender callbackSender) {
        handles.openBucket(OWNER_ID, scope);
        final FakePluginContext ctx = FakePluginContext.builder().build();
        return new PythonSdkGatewaySession(
                OWNER_ID,
                ctx,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                callbackSender,
                Duration.ofSeconds(3));
    }

    private static Object msgpackRoundTrip(final Object value) throws IOException {
        return MessagePackCodec.decode(MessagePackCodec.encode(value));
    }

    @Test
    void everyPublicSdkThrowableWithDomainAccessorsIsEncodedWithMatchingSnakeCaseKeys() throws Exception {
        final List<Class<? extends Throwable>> sdkThrowables = discoverPublicSdkThrowables();
        assertFalse(sdkThrowables.isEmpty(), "Expected to discover public :sdk Throwable subclasses");

        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final PythonSdkGatewaySession session = newSession(scope, handles, (cb, ctx, args) -> {});

            final List<String> violations = evaluateExceptionFieldCoverage(
                    sdkThrowables, STRUCTURED_EXCEPTION_FACTORIES, session::encodeExceptionFields);
            assertTrue(
                    violations.isEmpty(),
                    "Gateway encodeExceptionFields contract violations:\n" + String.join("\n", violations));
        } finally {
            scope.close();
        }
    }

    @Test
    void contractVerifierFailsClosedAndReportsMissingExceptionClassAndFieldKeys() {
        final List<String> missingBranchViolations = evaluateExceptionFieldCoverage(
                List.of(SyntheticUnhandledSdkException.class),
                Map.of(SyntheticUnhandledSdkException.class, () -> new SyntheticUnhandledSdkException("E_SYNTH", 9)),
                failure -> Map.of());
        assertEquals(1, missingBranchViolations.size(), "Expected a single violation for unencoded exception");
        final String missingBranchMsg = missingBranchViolations.get(0);
        assertTrue(
                missingBranchMsg.contains("SyntheticUnhandledSdkException"),
                "Violation must report offending exception class name: " + missingBranchMsg);
        assertTrue(
                missingBranchMsg.contains("diagnostic_code"),
                "Violation must report missing snake_case field key 'diagnostic_code': " + missingBranchMsg);
        assertTrue(
                missingBranchMsg.contains("conflict_index"),
                "Violation must report missing snake_case field key 'conflict_index': " + missingBranchMsg);

        final List<String> missingFactoryViolations = evaluateExceptionFieldCoverage(
                List.of(SyntheticUnhandledSdkException.class), Map.of(), failure -> Map.of());
        assertEquals(1, missingFactoryViolations.size(), "Expected violation when factory is unregistered");
        assertTrue(
                missingFactoryViolations.get(0).contains("SyntheticUnhandledSdkException"),
                "Unregistered factory violation must name the exception class");
        assertTrue(
                missingFactoryViolations.get(0).contains("diagnostic_code"),
                "Unregistered factory violation must list expected snake_case keys");
    }

    @Test
    void animationTimelineEditExceptionEncodesIssuesAcrossRpcFutureAndWireThrowableChannels() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final AtomicReference<Map<String, Object>> asyncFutureError = new AtomicReference<>();
            final PythonSdkGatewaySession session =
                    newSession(scope, handles, new PythonSdkGatewaySession.CallbackSender() {
                        @Override
                        public void sendAsyncCallback(
                                final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                        @Override
                        public void sendFutureCompleted(
                                final long futureHandleId,
                                final boolean ok,
                                final Object wireValue,
                                final Map<String, Object> wireError) {
                            assertFalse(ok, "Failed async future must report ok=false");
                            asyncFutureError.set(wireError);
                        }
                    });

            final AnimationTimelineEditIssue issue = sampleTimelineEditIssue();
            final AnimationTimelineEditException ex = new AnimationTimelineEditException(List.of(issue));

            // 1. Sync RPC channel (used by PythonWorkerFrameRouter.sendRpcError)
            final Map<String, Object> rpcFields = session.encodeExceptionFields(ex);
            assertAnimationTimelineEditFields(rpcFields, issue);
            final Map<?, ?> rpcFieldsRoundTripped = assertInstanceOf(Map.class, msgpackRoundTrip(rpcFields));
            assertAnimationTimelineEditFields(rpcFieldsRoundTripped, issue);

            // 2a. Already-completed failed CompletableFuture channel
            final Object doneFutureWire = session.toWire(CompletableFuture.failedFuture(ex));
            final Map<?, ?> doneFutureMap = assertInstanceOf(Map.class, msgpackRoundTrip(doneFutureWire));
            assertEquals(Boolean.TRUE, doneFutureMap.get("done"));
            assertEquals(Boolean.FALSE, doneFutureMap.get("ok"));
            final Map<?, ?> doneErrMap = assertInstanceOf(Map.class, doneFutureMap.get("err"));
            assertEquals(AnimationTimelineEditException.class.getName(), doneErrMap.get("type"));
            assertAnimationTimelineEditFields(assertInstanceOf(Map.class, doneErrMap.get("fields")), issue);

            // 2b. Pending CompletableFuture completing exceptionally later (FUT_DONE push)
            final CompletableFuture<String> pending = new CompletableFuture<>();
            final Map<?, ?> pendingWire = assertInstanceOf(Map.class, session.toWire(pending));
            assertEquals(Boolean.FALSE, pendingWire.get("done"));
            pending.completeExceptionally(ex);
            final Map<String, Object> pushedErr = asyncFutureError.get();
            assertNotNull(pushedErr, "Expected FUT_DONE callback to receive wireError");
            assertEquals(AnimationTimelineEditException.class.getName(), pushedErr.get("type"));
            assertAnimationTimelineEditFields(assertInstanceOf(Map.class, pushedErr.get("fields")), issue);

            // 3. Wire Throwable channel (GatewayWireEncoder $err payload)
            final Object throwableWire = session.toWire(ex);
            final Map<?, ?> throwableMap = assertInstanceOf(Map.class, msgpackRoundTrip(throwableWire));
            assertEquals(AnimationTimelineEditException.class.getName(), throwableMap.get("$err"));
            assertAnimationTimelineEditFields(assertInstanceOf(Map.class, throwableMap.get("fields")), issue);
        } finally {
            scope.close();
        }
    }

    @Test
    void emptyVertexWeightsExceptionEncodesVertexIndexAcrossRpcFutureAndWireThrowableChannels() throws Exception {
        final DisposableScope scope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            final AtomicReference<Map<String, Object>> asyncFutureError = new AtomicReference<>();
            final PythonSdkGatewaySession session =
                    newSession(scope, handles, new PythonSdkGatewaySession.CallbackSender() {
                        @Override
                        public void sendAsyncCallback(
                                final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                        @Override
                        public void sendFutureCompleted(
                                final long futureHandleId,
                                final boolean ok,
                                final Object wireValue,
                                final Map<String, Object> wireError) {
                            assertFalse(ok, "Failed async future must report ok=false");
                            asyncFutureError.set(wireError);
                        }
                    });

            final int offendingVertex = 42;
            final EmptyVertexWeightsException ex =
                    new EmptyVertexWeightsException(offendingVertex, "Vertex 42 lost all valid influences");

            // 1. Sync RPC channel (used by PythonWorkerFrameRouter.sendRpcError)
            final Map<String, Object> rpcFields = session.encodeExceptionFields(ex);
            assertEquals(Set.of("vertex_index"), rpcFields.keySet());
            assertEquals(
                    offendingVertex,
                    assertInstanceOf(Number.class, rpcFields.get("vertex_index"))
                            .intValue());
            final Map<?, ?> rpcFieldsRoundTripped = assertInstanceOf(Map.class, msgpackRoundTrip(rpcFields));
            assertEquals(
                    offendingVertex,
                    assertInstanceOf(Number.class, rpcFieldsRoundTripped.get("vertex_index"))
                            .intValue());

            // 2a. Already-completed failed CompletableFuture channel
            final Object doneFutureWire = session.toWire(CompletableFuture.failedFuture(ex));
            final Map<?, ?> doneFutureMap = assertInstanceOf(Map.class, msgpackRoundTrip(doneFutureWire));
            assertEquals(Boolean.TRUE, doneFutureMap.get("done"));
            assertEquals(Boolean.FALSE, doneFutureMap.get("ok"));
            final Map<?, ?> doneErrMap = assertInstanceOf(Map.class, doneFutureMap.get("err"));
            assertEquals(EmptyVertexWeightsException.class.getName(), doneErrMap.get("type"));
            final Map<?, ?> doneFields = assertInstanceOf(Map.class, doneErrMap.get("fields"));
            assertEquals(
                    offendingVertex,
                    assertInstanceOf(Number.class, doneFields.get("vertex_index"))
                            .intValue());

            // 2b. Pending CompletableFuture completing exceptionally later (FUT_DONE push)
            final CompletableFuture<String> pending = new CompletableFuture<>();
            final Map<?, ?> pendingWire = assertInstanceOf(Map.class, session.toWire(pending));
            assertEquals(Boolean.FALSE, pendingWire.get("done"));
            pending.completeExceptionally(ex);
            final Map<String, Object> pushedErr = asyncFutureError.get();
            assertNotNull(pushedErr, "Expected FUT_DONE callback to receive wireError");
            assertEquals(EmptyVertexWeightsException.class.getName(), pushedErr.get("type"));
            final Map<?, ?> pushedFields = assertInstanceOf(Map.class, pushedErr.get("fields"));
            assertEquals(
                    offendingVertex,
                    assertInstanceOf(Number.class, pushedFields.get("vertex_index"))
                            .intValue());

            // 3. Wire Throwable channel (GatewayWireEncoder $err payload)
            final Object throwableWire = session.toWire(ex);
            final Map<?, ?> throwableMap = assertInstanceOf(Map.class, msgpackRoundTrip(throwableWire));
            assertEquals(EmptyVertexWeightsException.class.getName(), throwableMap.get("$err"));
            final Map<?, ?> wireFields = assertInstanceOf(Map.class, throwableMap.get("fields"));
            assertEquals(
                    offendingVertex,
                    assertInstanceOf(Number.class, wireFields.get("vertex_index"))
                            .intValue());
        } finally {
            scope.close();
        }
    }

    private static void assertAnimationTimelineEditFields(
            final Map<?, ?> fields, final AnimationTimelineEditIssue expectedIssue) {
        assertEquals(Set.of("issues"), fields.keySet());
        final List<?> issues = assertInstanceOf(List.class, fields.get("issues"));
        assertEquals(1, issues.size());
        final Map<?, ?> wireRecord = assertInstanceOf(Map.class, issues.get(0));
        assertEquals(AnimationTimelineEditIssue.class.getName(), wireRecord.get("$r"));
        final Map<?, ?> recordFields = assertInstanceOf(Map.class, wireRecord.get("f"));
        final Map<?, ?> codeEnum = assertInstanceOf(Map.class, recordFields.get("code"));
        assertEquals(AnimationTimelineEditIssue.EditIssueCode.class.getName(), codeEnum.get("$e"));
        assertEquals(expectedIssue.code().name(), codeEnum.get("v"));
        assertEquals(expectedIssue.trackGuid().orElseThrow(), recordFields.get("track_guid"));
        assertEquals(expectedIssue.attributeGuid().orElseThrow(), recordFields.get("attribute_guid"));
        assertEquals(
                expectedIssue.sourceFrame().getAsInt(),
                assertInstanceOf(Number.class, recordFields.get("source_frame")).intValue());
        assertEquals(
                expectedIssue.targetFrame().getAsInt(),
                assertInstanceOf(Number.class, recordFields.get("target_frame")).intValue());
        assertEquals(expectedIssue.message(), recordFields.get("message"));
    }

    static List<String> evaluateExceptionFieldCoverage(
            final List<Class<? extends Throwable>> throwableTypes,
            final Map<Class<? extends Throwable>, Supplier<? extends Throwable>> factories,
            final Function<Throwable, Map<String, Object>> encoder) {
        final List<String> violations = new ArrayList<>();
        final Map<String, Class<? extends Throwable>> sortedTypes = new TreeMap<>();
        for (final Class<? extends Throwable> type : throwableTypes) {
            sortedTypes.put(type.getName(), type);
        }
        for (final Class<? extends Throwable> type : sortedTypes.values()) {
            final Set<String> expectedKeys = expectedSnakeCaseAccessorKeys(type);
            if (expectedKeys.isEmpty()) {
                continue;
            }
            final Supplier<? extends Throwable> factory = factories.get(type);
            if (factory == null) {
                violations.add(type.getName()
                        + " declares/inherits zero-arg domain accessors "
                        + expectedKeys
                        + " but is missing a test factory in GatewayExceptionFieldEncodingContractTest"
                        + " (ensure GatewayStreamAndFutureManager.encodeExceptionFields and"
                        + " sdk/api-contracts/python-bridge-wire-contract.json cover it).");
                continue;
            }
            final Throwable instance = factory.get();
            final Map<String, Object> encoded = encoder.apply(instance);
            final Set<String> actualKeys = new TreeSet<>(encoded.keySet());
            if (!actualKeys.equals(expectedKeys)) {
                final Set<String> missing = new LinkedHashSet<>(expectedKeys);
                missing.removeAll(actualKeys);
                final Set<String> extra = new LinkedHashSet<>(actualKeys);
                extra.removeAll(expectedKeys);
                violations.add(type.getName()
                        + ": encodeExceptionFields key mismatch (expected="
                        + expectedKeys
                        + ", actual="
                        + actualKeys
                        + ", missing="
                        + missing
                        + ", extra="
                        + extra
                        + ")");
            }
        }
        return violations;
    }

    static Set<String> expectedSnakeCaseAccessorKeys(final Class<? extends Throwable> exceptionType) {
        final Set<String> keys = new TreeSet<>();
        for (final Method method : exceptionType.getMethods()) {
            if (Modifier.isStatic(method.getModifiers())
                    || method.isSynthetic()
                    || method.isBridge()
                    || method.getParameterCount() != 0
                    || method.getReturnType() == void.class) {
                continue;
            }
            if (THROWABLE_ZERO_ARG_METHODS.contains(method.getName())) {
                continue;
            }
            keys.add(toSnakeCase(method.getName()));
        }
        return keys;
    }

    private static String toSnakeCase(final String javaName) {
        final String step1 = CAMEL_1.matcher(javaName).replaceAll("$1_$2");
        final String snake = CAMEL_2.matcher(step1).replaceAll("$1_$2").toLowerCase(Locale.ROOT);
        return PYTHON_RESERVED.contains(snake) ? snake + "_" : snake;
    }

    private static List<Class<? extends Throwable>> discoverPublicSdkThrowables() throws Exception {
        final URI codeLocation = CubismServiceException.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI();
        final Path root = Path.of(codeLocation);
        final List<String> classNames = new ArrayList<>();
        if (Files.isDirectory(root)) {
            final Path pkgDir = root.resolve(SDK_PACKAGE_PATH);
            try (var stream = Files.walk(pkgDir)) {
                stream.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                    final String rel = root.relativize(p).toString().replace(File.separatorChar, '/');
                    if (rel.startsWith(SDK_PACKAGE_PATH) && !rel.endsWith("/package-info.class")) {
                        classNames.add(rel.substring(0, rel.length() - ".class".length())
                                .replace('/', '.'));
                    }
                });
            }
        } else {
            try (JarFile jar = new JarFile(root.toFile())) {
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final String name = entries.nextElement().getName();
                    if (name.startsWith(SDK_PACKAGE_PATH)
                            && name.endsWith(".class")
                            && !name.endsWith("/package-info.class")) {
                        classNames.add(name.substring(0, name.length() - ".class".length())
                                .replace('/', '.'));
                    }
                }
            }
        }
        classNames.sort(String::compareTo);
        final List<Class<? extends Throwable>> throwables = new ArrayList<>();
        final ClassLoader loader = CubismServiceException.class.getClassLoader();
        for (final String className : classNames) {
            final Class<?> cls = Class.forName(className, false, loader);
            if (!cls.isAnnotation()
                    && !cls.isSynthetic()
                    && isGloballyPublic(cls)
                    && Throwable.class.isAssignableFrom(cls)) {
                throwables.add(cls.asSubclass(Throwable.class));
            }
        }
        return throwables;
    }

    private static boolean isGloballyPublic(final Class<?> cls) {
        Class<?> current = cls;
        while (current != null) {
            if (!Modifier.isPublic(current.getModifiers())) {
                return false;
            }
            current = current.getEnclosingClass();
        }
        return true;
    }

    private static final class SyntheticUnhandledSdkException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        private final String diagnosticCode;
        private final int conflictIndex;

        private SyntheticUnhandledSdkException(final String diagnosticCode, final int conflictIndex) {
            super(diagnosticCode);
            this.diagnosticCode = diagnosticCode;
            this.conflictIndex = conflictIndex;
        }

        public String diagnosticCode() {
            return diagnosticCode;
        }

        public int conflictIndex() {
            return conflictIndex;
        }
    }
}
