package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.test.Stubs;
import java.lang.instrument.Instrumentation;
import java.lang.instrument.UnmodifiableClassException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class VerifiedTextureAtlasAutoLayoutHookInstallerTest {

    @Test
    void requiresDedicatedAuthorizationAndRestoresTheRetransformedClassOnClose() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = instrumentation(calls);

        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(Set.of("cubism.texture-atlas.layout.write")),
                        Target.class.getClassLoader()));
        assertEquals(List.of(), calls);

        try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.3.02",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID)),
                        Target.class.getClassLoader())) {
            installer.install();
        }

        assertEquals(
                List.of(
                        "add:true",
                        "add:true",
                        "add:true",
                        "retransform:" + Target.class.getName(),
                        "remove",
                        "remove",
                        "remove",
                        "retransform:" + Target.class.getName()),
                calls);
    }

    @Test
    void admits5303AndRestoresDistinctRetransformedDialogAndStatisticsTargetsOnClose() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation =
                instrumentation(calls, new Class<?>[][] {{Target.class, DialogTarget.class, StatisticsTarget.class}});

        try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.3.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID),
                                DialogTarget.class.getName().replace('.', '/'),
                                StatisticsTarget.class.getName().replace('.', '/')),
                        Target.class.getClassLoader())) {
            installer.install();
        }

        final String batched =
                Target.class.getName() + "," + DialogTarget.class.getName() + "," + StatisticsTarget.class.getName();
        assertEquals(
                List.of(
                        "add:true",
                        "add:true",
                        "add:true",
                        "retransform:" + batched,
                        "remove",
                        "remove",
                        "remove",
                        "retransform:" + batched),
                calls);
    }

    @Test
    void fallsBackIndividuallyOnBatchInstallFailurePreservingFailOpenDialogAndStatistics() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = instrumentationWithFailures(
                calls,
                new Class<?>[][] {{Target.class, DialogTarget.class, StatisticsTarget.class}},
                Set.of(DialogTarget.class),
                Set.of());

        try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.3.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID),
                                DialogTarget.class.getName().replace('.', '/'),
                                StatisticsTarget.class.getName().replace('.', '/')),
                        Target.class.getClassLoader())) {
            assertEquals(VerifiedTextureAtlasAutoLayoutHookInstaller.Installation.RETRANSFORMED, installer.install());
        }

        assertEquals(
                List.of(
                        "add:true",
                        "add:true",
                        "add:true",
                        "retransform-fail:"
                                + Target.class.getName()
                                + ","
                                + DialogTarget.class.getName()
                                + ","
                                + StatisticsTarget.class.getName(),
                        "retransform:" + Target.class.getName(),
                        "retransform-fail:" + DialogTarget.class.getName(),
                        "retransform:" + StatisticsTarget.class.getName(),
                        "remove",
                        "remove",
                        "remove",
                        "retransform:" + Target.class.getName() + "," + StatisticsTarget.class.getName()),
                calls);
    }

    @Test
    void fallsBackIndividuallyOnBatchInstallFailureClosingCoreOnCoreFailure() {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = instrumentationWithFailures(
                calls,
                new Class<?>[][] {{Target.class, DialogTarget.class, StatisticsTarget.class}},
                Set.of(Target.class),
                Set.of());

        final VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.3.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID),
                                DialogTarget.class.getName().replace('.', '/'),
                                StatisticsTarget.class.getName().replace('.', '/')),
                        Target.class.getClassLoader());
        assertThrows(UnmodifiableClassException.class, installer::install);
        assertEquals(
                List.of(
                        "add:true",
                        "add:true",
                        "add:true",
                        "retransform-fail:"
                                + Target.class.getName()
                                + ","
                                + DialogTarget.class.getName()
                                + ","
                                + StatisticsTarget.class.getName(),
                        "retransform-fail:" + Target.class.getName(),
                        "remove",
                        "remove",
                        "remove"),
                calls);
    }

    @Test
    void fallsBackIndividuallyOnBatchCloseFailureSoSiblingClassesStillRestore() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = instrumentationWithFailures(
                calls,
                new Class<?>[][] {{Target.class, DialogTarget.class, StatisticsTarget.class}},
                Set.of(),
                Set.of(Target.class));

        final VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.3.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID),
                                DialogTarget.class.getName().replace('.', '/'),
                                StatisticsTarget.class.getName().replace('.', '/')),
                        Target.class.getClassLoader());
        installer.install();
        assertThrows(IllegalStateException.class, installer::close);

        final String batched =
                Target.class.getName() + "," + DialogTarget.class.getName() + "," + StatisticsTarget.class.getName();
        assertEquals(
                List.of(
                        "add:true",
                        "add:true",
                        "add:true",
                        "retransform:" + batched,
                        "remove",
                        "remove",
                        "remove",
                        "retransform-fail:" + batched,
                        "retransform-fail:" + Target.class.getName(),
                        "retransform:" + DialogTarget.class.getName(),
                        "retransform:" + StatisticsTarget.class.getName()),
                calls);
    }

    /**
     * A registered transformer alone does not rewrite host bytes. When the automatic-layout class
     * is not loaded yet the installation must say so instead of claiming a completed rewrite.
     */
    @Test
    void reportsArmedNotLoadedWhenTheAutomaticLayoutClassIsNotLoaded() throws Exception {
        final List<String> calls = new ArrayList<>();
        final Instrumentation instrumentation = instrumentation(calls, new Class<?>[][] {{}});

        try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.3.02",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID)),
                        Target.class.getClassLoader())) {
            assertEquals(
                    VerifiedTextureAtlasAutoLayoutHookInstaller.Installation.ARMED_NOT_LOADED, installer.install());
        }
    }

    @Test
    void reportsRetransformedWhenTheAutomaticLayoutClassIsRewritten() throws Exception {
        final List<String> calls = new ArrayList<>();

        try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation(calls),
                        resolver(
                                "5.3.02",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID)),
                        Target.class.getClassLoader())) {
            assertEquals(VerifiedTextureAtlasAutoLayoutHookInstaller.Installation.RETRANSFORMED, installer.install());
            assertEquals(
                    VerifiedTextureAtlasAutoLayoutHookInstaller.Installation.RETRANSFORMED,
                    installer.install(),
                    "a repeated install reports the same rewrite result");
        }
    }

    @Test
    void admits5000Through5305AndInstallsStatisticsTransformerOnAllReviewedVersions() throws Exception {
        final String batched =
                Target.class.getName() + "," + DialogTarget.class.getName() + "," + StatisticsTarget.class.getName();
        for (String version : List.of("5.0.00", "5.0.04", "5.0.05", "5.1.03", "5.2.00", "5.3.05")) {
            final List<String> calls = new ArrayList<>();
            final Instrumentation instrumentation = instrumentation(
                    calls, new Class<?>[][] {{Target.class, DialogTarget.class, StatisticsTarget.class}});
            try (VerifiedTextureAtlasAutoLayoutHookInstaller installer =
                    VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                            instrumentation,
                            resolver(
                                    version,
                                    VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                    Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID),
                                    DialogTarget.class.getName().replace('.', '/'),
                                    StatisticsTarget.class.getName().replace('.', '/')),
                            Target.class.getClassLoader())) {
                installer.install();
            }
            assertEquals(
                    List.of(
                            "add:true",
                            "add:true",
                            "add:true",
                            "retransform:" + batched,
                            "remove",
                            "remove",
                            "remove",
                            "retransform:" + batched),
                    calls,
                    "statistics transformer must be installed and restored on " + version);
        }
    }

    @Test
    void admitsExact52AndRejectsUnsupportedVersion() {
        final Instrumentation instrumentation = instrumentation(new ArrayList<>());
        VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.2.03",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID)),
                        Target.class.getClassLoader())
                .close();

        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation,
                        resolver(
                                "5.4.00",
                                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID)),
                        Target.class.getClassLoader()));
    }

    @Test
    void rejectsAuthorizedVoidUiEntry() {
        final Instrumentation instrumentation = instrumentation(new ArrayList<>());
        final String owner = Target.class.getName().replace('.', '/');
        final VerifiedMemberResolver resolver = TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasAutoLayoutHookInstaller.CAPABILITY_ID),
                List.of(StaticSelector.method(
                        VerifiedTextureAtlasAutoLayoutHookInstaller.AUTO_LAYOUT_ALIAS,
                        owner,
                        "openDialog",
                        "(Ljava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC)),
                Target.class.getClassLoader());

        assertThrows(
                IllegalArgumentException.class,
                () -> VerifiedTextureAtlasAutoLayoutHookInstaller.fromVerifiedResolver(
                        instrumentation, resolver, Target.class.getClassLoader()));
    }

    private VerifiedMemberResolver resolver(final Set<String> capabilities) {
        return resolver("5.3.02", VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID, capabilities);
    }

    private VerifiedMemberResolver resolver(
            final String version, final String adapterSliceId, final Set<String> capabilities) {
        final String owner = Target.class.getName().replace('.', '/');
        return resolver(version, adapterSliceId, capabilities, owner, owner);
    }

    private VerifiedMemberResolver resolver(
            final String version,
            final String adapterSliceId,
            final Set<String> capabilities,
            final String dialogOwner,
            final String statisticsOwner) {
        final String owner = Target.class.getName().replace('.', '/');
        final List<StaticSelector> selectors = new ArrayList<>();
        selectors.add(StaticSelector.method(
                VerifiedTextureAtlasAutoLayoutHookInstaller.AUTO_LAYOUT_ALIAS,
                owner,
                "a",
                "(Ljava/lang/Object;)Z",
                StaticSelector.ACCESS_PUBLIC));
        for (String alias : nativeInvocationAliases(version)) {
            selectors.add(StaticSelector.classSelector(alias, owner));
        }
        for (String alias : dialogInjectionAliases(version)) {
            if (alias.equals(VerifiedTextureAtlasAutoLayoutHookInstaller.DIALOG_INIT_ALIAS)) {
                selectors.add(StaticSelector.method(
                        alias, dialogOwner, "openDialog", "(Ljava/lang/Object;)V", StaticSelector.ACCESS_PUBLIC));
            } else {
                selectors.add(StaticSelector.classSelector(alias, dialogOwner));
            }
        }
        for (String alias : statisticsAliases(version)) {
            if (alias.equals(VerifiedTextureAtlasAutoLayoutHookInstaller.STATISTICS_VIEW_INIT_ALIAS)) {
                selectors.add(StaticSelector.method(
                        alias, statisticsOwner, "openView", "(Ljava/lang/Object;)V", StaticSelector.ACCESS_PUBLIC));
            } else {
                selectors.add(StaticSelector.classSelector(alias, statisticsOwner));
            }
        }
        return TestVerifiedResolvers.create(
                version, adapterSliceId, capabilities, selectors, Target.class.getClassLoader());
    }

    private static Set<String> nativeInvocationAliases(final String version) {
        return profileForTest(version).nativeInvocationAliases();
    }

    private static Set<String> dialogInjectionAliases(final String version) {
        return profileForTest(version).dialogInjectionAliases();
    }

    private static Set<String> statisticsAliases(final String version) {
        return profileForTest(version).statisticsAliases();
    }

    private static VerifiedTextureAtlasSelectorContract.Profile profileForTest(final String version) {
        return VerifiedTextureAtlasSelectorContract.profileFor(version)
                .orElseGet(() -> VerifiedTextureAtlasSelectorContract.profileFor("5.3.02")
                        .orElseThrow());
    }

    private Instrumentation instrumentation(final List<String> calls) {
        return instrumentation(calls, new Class<?>[][] {{Target.class, DialogTarget.class, StatisticsTarget.class}});
    }

    private Instrumentation instrumentation(final List<String> calls, final Class<?>[][] loaded) {
        return instrumentationWithFailures(calls, loaded, Set.of(), Set.of());
    }

    private Instrumentation instrumentationWithFailures(
            final List<String> calls,
            final Class<?>[][] loaded,
            final Set<Class<?>> failOnInstall,
            final Set<Class<?>> failOnClose) {
        final boolean[] closing = {false};
        return (Instrumentation) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Instrumentation.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "isRetransformClassesSupported" -> true;
                    case "addTransformer" -> {
                        calls.add("add:" + arguments[1]);
                        yield null;
                    }
                    case "getAllLoadedClasses" -> loaded[0];
                    case "isModifiableClass" -> true;
                    case "retransformClasses" -> {
                        final Class<?>[] targets = (Class<?>[]) arguments[0];
                        final String names =
                                Arrays.stream(targets).map(Class::getName).collect(Collectors.joining(","));
                        final Set<Class<?>> failing = closing[0] ? failOnClose : failOnInstall;
                        final boolean shouldFail = Arrays.stream(targets).anyMatch(failing::contains);
                        if (shouldFail) {
                            calls.add("retransform-fail:" + names);
                            throw new UnmodifiableClassException("simulated failure for " + names);
                        }
                        calls.add("retransform:" + names);
                        yield null;
                    }
                    case "removeTransformer" -> {
                        closing[0] = true;
                        calls.add("remove");
                        yield true;
                    }
                    default -> defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(final Class<?> type) {
        return Stubs.defaultValue(type);
    }

    public static final class Target {
        public boolean a(final Object cancellation) {
            return false;
        }
    }

    public static final class DialogTarget {
        public void openDialog(final Object settings) {}
    }

    public static final class StatisticsTarget {
        public void openView(final Object model) {}
    }
}
