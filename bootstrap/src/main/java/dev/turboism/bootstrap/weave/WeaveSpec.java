package dev.turboism.bootstrap.weave;

import java.lang.instrument.ClassFileTransformer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Everything one verified hook declares. Immutable, and free of any protocol statement: the routine
 * owns admission ordering, registration, retransformation and the restoration proof.
 *
 * @param admission how the hook is admitted (policy id, kill-switch semantics, JVM predicate)
 * @param feature the human feature name used in every failure message
 * @param resolver the hook's reviewed-target expression
 * @param plan target factory and post-check
 * @param bridge builds the hook's own slot bridge from the bound contract, or
 *     {@link BridgeFactory#none()}
 * @param effects install/close side effects, or {@link WeaveEffects#none()}
 * @param options lifecycle and teardown policy options, defaulting to {@link Options#DEFAULT}
 * @param <T> the target/profile type the hook installs with
 */
public record WeaveSpec<T>(
        Admission admission,
        String feature,
        TargetResolver<T> resolver,
        WeavePlan<T> plan,
        BridgeFactory<T> bridge,
        WeaveEffects<T> effects,
        Options options) {

    /**
     * Creates a new {@code WeaveSpec}, defaulting {@code options} to {@link Options#DEFAULT}.
     *
     * @param admission how the hook is admitted
     * @param feature the human feature name used in every failure message
     * @param resolver the hook's reviewed-target expression
     * @param plan target factory and post-check
     * @param bridge builds the hook's own slot bridge
     * @param effects install/close side effects
     * @param options lifecycle and teardown policy options
     */
    public WeaveSpec {
        options = options != null ? options : Options.DEFAULT;
    }

    /**
     * Convenience constructor using {@link Options#DEFAULT}.
     *
     * @param admission how the hook is admitted
     * @param feature the human feature name used in every failure message
     * @param resolver the hook's reviewed-target expression
     * @param plan target factory and post-check
     * @param bridge builds the hook's own slot bridge, or {@link BridgeFactory#none()}
     * @param effects install/close side effects, or {@link WeaveEffects#none()}
     */
    public WeaveSpec(
            final Admission admission,
            final String feature,
            final TargetResolver<T> resolver,
            final WeavePlan<T> plan,
            final BridgeFactory<T> bridge,
            final WeaveEffects<T> effects) {
        this(admission, feature, resolver, plan, bridge, effects, Options.DEFAULT);
    }

    /**
     * Builds a {@link WeaveSpec} for selector- or profile-driven hooks whose target classes may load
     * lazily and do not require artifact digest attestation.
     *
     * @param hookId admission hook identifier
     * @param feature human-readable feature name for diagnostics
     * @param targetBinaryNames binary class names of observed/eagerly-retransformed target owners
     * @param transformerFactory builds the transformers to register in order
     * @param installBridge optional bridge install callback (before transformer registration)
     * @param uninstallBridge optional bridge uninstall callback (on teardown)
     * @param afterRetransform optional callback receiving the list of eagerly retransformed classes
     * @param options lifecycle and teardown policy options
     * @return immutable weave specification routed through {@link VerifiedInstall}
     */
    public static WeaveSpec<String> forLazyTargets(
            final String hookId,
            final String feature,
            final Collection<String> targetBinaryNames,
            final Supplier<List<ClassFileTransformer>> transformerFactory,
            final Runnable installBridge,
            final Runnable uninstallBridge,
            final Consumer<List<Class<?>>> afterRetransform,
            final Options options) {
        Objects.requireNonNull(hookId, "hookId");
        Objects.requireNonNull(feature, "feature");
        Objects.requireNonNull(targetBinaryNames, "targetBinaryNames");
        Objects.requireNonNull(transformerFactory, "transformerFactory");
        Objects.requireNonNull(options, "options");
        final List<String> binaryNames = List.copyOf(new LinkedHashSet<>(targetBinaryNames));
        final Set<String> internalNames = new LinkedHashSet<>(binaryNames.size());
        for (final String binaryName : binaryNames) {
            if (!binaryName.isEmpty()) {
                internalNames.add(binaryName.replace('.', '/'));
            }
        }
        final Set<String> targetInternalNames = Set.copyOf(internalNames);
        final WeavePlan<String> plan = WeavePlan.parallelPrepare(
                (ignored, source) -> {
                    final List<ClassFileTransformer> transformers =
                            List.copyOf(Objects.requireNonNull(transformerFactory.get(), "transformers"));
                    final List<WeaveTarget> targets = new ArrayList<>(transformers.size());
                    for (final ClassFileTransformer transformer : transformers) {
                        if (targetInternalNames.isEmpty()) {
                            targets.add(WeaveTarget.registeredOnly(transformer));
                        } else {
                            targets.add(WeaveTarget.registeredOnlyInternalNames(transformer, targetInternalNames));
                        }
                    }
                    return List.copyOf(targets);
                },
                WeavePlan.PostCheck.NONE);
        final BridgeFactory<String> bridgeFactory = installBridge == null && uninstallBridge == null
                ? BridgeFactory.none()
                : (ignored, ctx) -> BridgeLayer.of(
                        () -> {
                            if (installBridge != null) {
                                installBridge.run();
                            }
                        },
                        () -> {
                            if (uninstallBridge != null) {
                                uninstallBridge.run();
                            }
                        });
        final WeaveEffects<String> effects = afterRetransform == null
                ? WeaveEffects.none()
                : new WeaveEffects<>() {
                    @Override
                    public void confirmed(final VerifiedInstall<String> hook) {
                        afterRetransform.accept(hook.lastScannedTargets());
                    }
                };
        final Options effectiveOptions =
                options.toBuilder().postRegisterScanBinaryNames(binaryNames).build();
        return new WeaveSpec<>(
                new Admission(hookId, PolicyCheck.SKIP, JvmCheck.ANY),
                feature,
                ctx -> Optional.of(hookId),
                plan,
                bridgeFactory,
                effects,
                effectiveOptions);
    }

    /** Teardown restoration policy for a {@link VerifiedInstall} handle. */
    public enum RestorePolicy {
        /**
         * Standard {@link VerifiedInstall} teardown: removes transformers, withdraws effects,
         * retransforms rewritten owners, always closes the bridge (disarming host slot cells even
         * on restore failure), and retains open state for retry when removal or restoration fails.
         */
        DEFAULT,
        /**
         * Removes transformers, withdraws effects, retransforms rewritten owners, and closes the
         * bridge only after restoration succeeds; retains open state and live bridge for retry
         * when removal or restoration fails.
         */
        RETRYABLE_BEFORE_BRIDGE_CLOSE,
        /** Removes transformers, withdraws effects, and closes the bridge without retransforming owners. */
        NONE,
        /**
         * Removes transformers, withdraws effects, retransforms loaded owners, closes the bridge,
         * and settles the handle even if restoration fails.
         */
        ALWAYS,
        /**
         * Removes transformers, withdraws effects, closes the bridge, and performs best-effort
         * restoration of loaded owners (swallowing non-fatal restoration failures).
         */
        BEST_EFFORT_AFTER_BRIDGE_UNINSTALL
    }

    /**
     * Lifecycle and teardown policy options for {@link VerifiedInstall}.
     *
     * @param restorePolicy teardown restoration policy
     * @param requirePremain when {@code true}, requires {@code AttachmentMode.PREMAIN}
     * @param restoreObservedTargetsOnClose when {@code true}, restores loaded classes matching
     *     {@link WeaveTarget#observedInternalNames()} on close
     * @param useSnapshotOnRestore when {@code true}, uses the install-time {@link LoadedClassIndex}
     *     snapshot instead of enumerating fresh classes during restore
     * @param lenientRemoval when {@code true}, ignores a {@code false} verdict from
     *     {@link java.lang.instrument.Instrumentation#removeTransformer}
     * @param checkModifiableOnRestore when {@code true}, throws if a restore target is unmodifiable;
     *     when {@code false}, skips unmodifiable restore targets
     * @param retransformUnavailableMessage optional custom message when retransformation is unsupported
     * @param restoreFailureMessage optional custom message wrapping non-fatal restore failures
     * @param premainOnlyMessage optional custom message when {@code requirePremain} is violated
     * @param postRegisterScanBinaryNames binary class names scanned after bridge publication and
     *     transformer registration to collect already-loaded retransform targets
     */
    public record Options(
            RestorePolicy restorePolicy,
            boolean requirePremain,
            boolean restoreObservedTargetsOnClose,
            boolean useSnapshotOnRestore,
            boolean lenientRemoval,
            boolean checkModifiableOnRestore,
            String retransformUnavailableMessage,
            String restoreFailureMessage,
            String premainOnlyMessage,
            List<String> postRegisterScanBinaryNames) {

        /** Default options preserving the standard {@link VerifiedInstall} protocol. */
        public static final Options DEFAULT =
                new Options(RestorePolicy.DEFAULT, false, false, false, false, true, null, null, null, List.of());

        /**
         * Creates a new {@code Options} instance.
         *
         * @param restorePolicy teardown restoration policy
         * @param requirePremain when {@code true}, requires {@code AttachmentMode.PREMAIN}
         * @param restoreObservedTargetsOnClose when {@code true}, restores loaded classes matching observed names
         * @param useSnapshotOnRestore when {@code true}, uses the install-time snapshot during restore
         * @param lenientRemoval when {@code true}, ignores {@code false} verdicts from {@code removeTransformer}
         * @param checkModifiableOnRestore when {@code true}, throws if a restore target is unmodifiable
         * @param retransformUnavailableMessage optional custom message when retransformation is unsupported
         * @param restoreFailureMessage optional custom message wrapping non-fatal restore failures
         * @param premainOnlyMessage optional custom message when {@code requirePremain} is violated
         * @param postRegisterScanBinaryNames binary class names scanned after transformer registration
         */
        public Options {
            Objects.requireNonNull(restorePolicy, "restorePolicy");
            postRegisterScanBinaryNames =
                    postRegisterScanBinaryNames == null ? List.of() : List.copyOf(postRegisterScanBinaryNames);
        }

        /**
         * Creates a new builder initialized from {@link #DEFAULT}.
         *
         * @return a new builder
         */
        public static Builder builder() {
            return new Builder();
        }

        /**
         * Creates a new builder pre-populated with this {@code Options} instance's values.
         *
         * @return a new builder initialized from this instance
         */
        public Builder toBuilder() {
            return new Builder()
                    .restorePolicy(restorePolicy)
                    .requirePremain(requirePremain)
                    .restoreObservedTargetsOnClose(restoreObservedTargetsOnClose)
                    .useSnapshotOnRestore(useSnapshotOnRestore)
                    .lenientRemoval(lenientRemoval)
                    .checkModifiableOnRestore(checkModifiableOnRestore)
                    .retransformUnavailableMessage(retransformUnavailableMessage)
                    .restoreFailureMessage(restoreFailureMessage)
                    .premainOnlyMessage(premainOnlyMessage)
                    .postRegisterScanBinaryNames(postRegisterScanBinaryNames);
        }

        /** Fluent builder for {@link Options}. */
        public static final class Builder {
            private RestorePolicy restorePolicy = RestorePolicy.DEFAULT;
            private boolean requirePremain;
            private boolean restoreObservedTargetsOnClose;
            private boolean useSnapshotOnRestore;
            private boolean lenientRemoval;
            private boolean checkModifiableOnRestore = true;
            private String retransformUnavailableMessage;
            private String restoreFailureMessage;
            private String premainOnlyMessage;
            private List<String> postRegisterScanBinaryNames = List.of();

            private Builder() {}

            /**
             * Sets the teardown restoration policy.
             *
             * @param value teardown restoration policy
             * @return this builder
             */
            public Builder restorePolicy(final RestorePolicy value) {
                this.restorePolicy = Objects.requireNonNull(value, "restorePolicy");
                return this;
            }

            /**
             * Sets whether premain attachment is required.
             *
             * @param value whether premain attachment is required
             * @return this builder
             */
            public Builder requirePremain(final boolean value) {
                this.requirePremain = value;
                return this;
            }

            /**
             * Sets whether observed target names are restored on close.
             *
             * @param value whether observed target names are restored on close
             * @return this builder
             */
            public Builder restoreObservedTargetsOnClose(final boolean value) {
                this.restoreObservedTargetsOnClose = value;
                return this;
            }

            /**
             * Sets whether to reuse the install-time snapshot on restore.
             *
             * @param value whether to reuse the install-time snapshot on restore
             * @return this builder
             */
            public Builder useSnapshotOnRestore(final boolean value) {
                this.useSnapshotOnRestore = value;
                return this;
            }

            /**
             * Sets whether to tolerate {@code false} verdicts from {@code removeTransformer}.
             *
             * @param value whether to tolerate false removeTransformer verdicts
             * @return this builder
             */
            public Builder lenientRemoval(final boolean value) {
                this.lenientRemoval = value;
                return this;
            }

            /**
             * Sets whether unmodifiable restore targets throw instead of being skipped.
             *
             * @param value whether unmodifiable restore targets throw instead of being skipped
             * @return this builder
             */
            public Builder checkModifiableOnRestore(final boolean value) {
                this.checkModifiableOnRestore = value;
                return this;
            }

            /**
             * Sets a custom error message when retransformation is unsupported.
             *
             * @param value custom message when retransformation is unsupported
             * @return this builder
             */
            public Builder retransformUnavailableMessage(final String value) {
                this.retransformUnavailableMessage = value;
                return this;
            }

            /**
             * Sets a custom error message wrapping restore failures.
             *
             * @param value custom message wrapping restore failures
             * @return this builder
             */
            public Builder restoreFailureMessage(final String value) {
                this.restoreFailureMessage = value;
                return this;
            }

            /**
             * Sets a custom error message when premain attachment is required.
             *
             * @param value custom message when premain attachment is required
             * @return this builder
             */
            public Builder premainOnlyMessage(final String value) {
                this.premainOnlyMessage = value;
                return this;
            }

            /**
             * Sets the binary class names scanned after bridge publication and transformer registration
             * to collect already-loaded retransform targets.
             *
             * @param value binary class names to scan after transformer registration, or {@code null}
             *     for an empty list
             * @return this builder
             */
            public Builder postRegisterScanBinaryNames(final Collection<String> value) {
                this.postRegisterScanBinaryNames = value == null ? List.of() : List.copyOf(value);
                return this;
            }

            /**
             * Builds the immutable {@link Options} value.
             *
             * @return immutable {@link Options}
             */
            public Options build() {
                return new Options(
                        restorePolicy,
                        requirePremain,
                        restoreObservedTargetsOnClose,
                        useSnapshotOnRestore,
                        lenientRemoval,
                        checkModifiableOnRestore,
                        retransformUnavailableMessage,
                        restoreFailureMessage,
                        premainOnlyMessage,
                        postRegisterScanBinaryNames);
            }
        }
    }
}
