package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.IntStream;

/** Per-plugin permission checked texture-atlas layout service. */
public final class RuntimeTextureAtlasLayoutService
        implements TextureAtlasLayoutService, dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService {

    /** Read permission. */
    public static final String READ_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_READ;
    /** Write permission. */
    public static final String WRITE_PERMISSION = PermissionIds.TURBOISM_CUBISM_MODEL_WRITE;

    private static final String CAPABILITY = "cubism.texture-atlas.layout";

    private final TextureAtlasLifecycleEvents lifecycleEvents;
    private final TextureAtlasLayoutCoordinator coordinator;
    private final CubismPermissionGate permissionGate;
    private final TextureAtlasNativeInvocationCoordinator nativeInvocations;
    private final Object ownerToken = new Object();

    /**
     * Creates a new {@code RuntimeTextureAtlasLayoutService} instance.
     *
     * @param coordinator the coordinator
     * @param permissionGate the permission gate
     */
    public RuntimeTextureAtlasLayoutService(
            final TextureAtlasLayoutCoordinator coordinator, final CubismPermissionGate permissionGate) {
        this(coordinator, permissionGate, new TextureAtlasNativeInvocationCoordinator());
    }

    /**
     * Creates a new {@code RuntimeTextureAtlasLayoutService} instance.
     *
     * @param coordinator the coordinator
     * @param permissionGate the permission gate
     * @param nativeInvocations the native invocations
     */
    public RuntimeTextureAtlasLayoutService(
            final TextureAtlasLayoutCoordinator coordinator,
            final CubismPermissionGate permissionGate,
            final TextureAtlasNativeInvocationCoordinator nativeInvocations) {
        this(
                coordinator,
                permissionGate,
                nativeInvocations,
                Objects.requireNonNull(coordinator, "coordinator").lifecycleEvents());
    }

    private RuntimeTextureAtlasLayoutService(
            final TextureAtlasLayoutCoordinator coordinator,
            final CubismPermissionGate permissionGate,
            final TextureAtlasNativeInvocationCoordinator nativeInvocations,
            final TextureAtlasLifecycleEvents lifecycleEvents) {
        this.coordinator = Objects.requireNonNull(coordinator, "coordinator");
        this.permissionGate = Objects.requireNonNull(permissionGate, "permissionGate");
        this.nativeInvocations = Objects.requireNonNull(nativeInvocations, "nativeInvocations");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
    }

    /**
     * Derives a lightweight layout-service view sharing this service's coordinator, native
     * invocations, and lifecycle event publisher while enforcing {@code narrowedGate}.
     *
     * @param narrowedGate narrowed Cubism permission gate; must not be null
     * @return a derived layout service bound to {@code narrowedGate}
     */
    public RuntimeTextureAtlasLayoutService withPermissionGate(final CubismPermissionGate narrowedGate) {
        return new RuntimeTextureAtlasLayoutService(coordinator, narrowedGate, nativeInvocations, lifecycleEvents);
    }

    /**
     * Attaches the session broker used for runtime-owned texture-atlas observations.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
    }

    /**
     * Both implemented service interfaces declare this probe; one override settles the diamond.
     * Reports whether a backend can serve layout calls: a connected coordinator provider or an
     * in-flight native invocation.
     */
    @Override
    public boolean isAvailable() {
        return coordinator.hasProvider() || nativeInvocations.current().isPresent();
    }

    @Override
    public Optional<TextureAtlasLayoutSnapshot> current() {
        permissionGate.require(READ_PERMISSION, "textureAtlasLayouts.current", CAPABILITY);
        final Optional<TextureAtlasNativeInvocationCoordinator.Invocation> nativeInvocation =
                nativeInvocations.current();
        if (nativeInvocation.isPresent()) {
            final TextureAtlasNativeInvocationCoordinator.Invocation invocation = nativeInvocation.orElseThrow();
            final TextureAtlasAuthoringState state = invocation.session().state();
            return Optional.of(new TextureAtlasLayoutSnapshot(
                    new NativeTarget(ownerToken, invocation),
                    state.documentId(),
                    state.modelId(),
                    state.atlasId(),
                    state.constraints(),
                    state.items(),
                    state.currentPlan()));
        }
        return coordinator.current().map(snapshot -> {
            final TextureAtlasAuthoringState state = snapshot.state();
            return new TextureAtlasLayoutSnapshot(
                    new RuntimeTarget(ownerToken, snapshot.generation(), state),
                    state.documentId(),
                    state.modelId(),
                    state.atlasId(),
                    state.constraints(),
                    state.items(),
                    state.currentPlan());
        });
    }

    @Override
    public TextureAtlasLayoutApplyResult apply(
            final TextureAtlasLayoutTarget target, final TextureAtlasLayoutPlan plan) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(plan, "plan");
        try {
            permissionGate.require(WRITE_PERMISSION, "textureAtlasLayouts.apply", CAPABILITY);
        } catch (CubismPermissionException exception) {
            return failed(TextureAtlasLayoutFailureCode.PERMISSION_DENIED, "Texture atlas write permission is denied.");
        }
        if (target instanceof NativeTarget nativeTarget) {
            final Optional<TextureAtlasNativeInvocationCoordinator.Invocation> current = nativeInvocations.current();
            if (!nativeTarget.ownedBy(ownerToken)
                    || current.isEmpty()
                    || current.orElseThrow() != nativeTarget.invocation()) {
                return failed(TextureAtlasLayoutFailureCode.TARGET_STALE, "The texture atlas target is stale.");
            }
            final TextureAtlasNativeInvocationCoordinator.Invocation invocation = current.orElseThrow();
            final TextureAtlasAuthoringState state = invocation.session().state();
            final Optional<String> issue = validate(state, plan, false);
            if (issue.isPresent()) {
                return failed(TextureAtlasLayoutFailureCode.PLAN_INVALID, issue.orElseThrow());
            }
            return applyNative(
                    invocation,
                    () -> invocation.session().apply(plan),
                    "Native texture atlas invocation rejected the validated plan.");
        }
        if (!(target instanceof RuntimeTarget runtimeTarget) || !runtimeTarget.ownedBy(ownerToken)) {
            return failed(TextureAtlasLayoutFailureCode.TARGET_STALE, "The texture atlas target is stale.");
        }
        final Optional<String> issue = validate(runtimeTarget.state(), plan, true);
        if (issue.isPresent()) {
            return failed(TextureAtlasLayoutFailureCode.PLAN_INVALID, issue.orElseThrow());
        }
        return coordinator.apply(runtimeTarget.generation(), runtimeTarget.state(), plan);
    }

    @Override
    public Optional<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot> currentPolygon() {
        permissionGate.require(READ_PERMISSION, "textureAtlasPolygonLayouts.currentPolygon", CAPABILITY);
        final Optional<TextureAtlasNativeInvocationCoordinator.Invocation> nativeInvocation =
                nativeInvocations.current();
        if (nativeInvocation.isEmpty()) {
            // polygon layouts are only exposed inside a native auto-layout
            // invocation, where the verified session supplies real contours
            return Optional.empty();
        }
        final TextureAtlasNativeInvocationCoordinator.Invocation invocation = nativeInvocation.orElseThrow();
        final var state = invocation.session().polygonState();
        return Optional.of(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot(
                new NativeTarget(ownerToken, invocation),
                "native-invocation",
                "native-model",
                "native-atlas",
                state.constraints(),
                state.items(),
                state.currentPlan()));
    }

    @Override
    public TextureAtlasLayoutApplyResult apply(
            final TextureAtlasLayoutTarget target,
            final dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan plan) {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(plan, "plan");
        try {
            permissionGate.require(WRITE_PERMISSION, "textureAtlasPolygonLayouts.apply", CAPABILITY);
        } catch (CubismPermissionException exception) {
            return failed(TextureAtlasLayoutFailureCode.PERMISSION_DENIED, "Texture atlas write permission is denied.");
        }
        if (!(target instanceof NativeTarget nativeTarget)) {
            return failed(
                    TextureAtlasLayoutFailureCode.TARGET_STALE,
                    "Polygon layouts only apply to a native automatic-layout target.");
        }
        final Optional<TextureAtlasNativeInvocationCoordinator.Invocation> current = nativeInvocations.current();
        if (!nativeTarget.ownedBy(ownerToken)
                || current.isEmpty()
                || current.orElseThrow() != nativeTarget.invocation()) {
            return failed(TextureAtlasLayoutFailureCode.TARGET_STALE, "The texture atlas target is stale.");
        }
        final TextureAtlasNativeInvocationCoordinator.Invocation invocation = current.orElseThrow();
        final var state = invocation.session().polygonState();
        final var violations = TextureAtlasPolygonPlanValidator.validate(state.items(), state.constraints(), plan);
        if (!violations.isEmpty()) {
            return failed(
                    TextureAtlasLayoutFailureCode.PLAN_INVALID,
                    violations.get(0).code() + ": " + violations.get(0).message());
        }
        return applyNative(
                invocation,
                () -> invocation.session().applyPolygon(plan),
                "Native texture atlas invocation rejected the validated polygon plan.");
    }

    TextureAtlasLayoutApplyResult applyNative(
            final TextureAtlasNativeInvocationCoordinator.Invocation invocation,
            final Supplier<TextureAtlasLayoutProvider.ApplyOutcome> applyAction,
            final String rejectedMessage) {
        if (lifecycleEvents
                .veto(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.empty())
                .isPresent()) {
            return failed(
                    TextureAtlasLayoutFailureCode.VETOED,
                    "A subscriber locked the texture atlas layout for this invocation.");
        }
        lifecycleEvents.before(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.empty());
        boolean afterPublished = false;
        try {
            final TextureAtlasLayoutProvider.ApplyOutcome outcome =
                    Objects.requireNonNull(applyAction.get(), "nativeSession.apply()");
            if (outcome == TextureAtlasLayoutProvider.ApplyOutcome.REJECTED) {
                afterPublished = true;
                lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, false, Optional.empty());
                return failed(TextureAtlasLayoutFailureCode.PROVIDER_REJECTED, rejectedMessage);
            }
            lifecycleEvents.on(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT);
            afterPublished = true;
            lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, true, Optional.empty());
            invocation.handled(true);
            return outcome == TextureAtlasLayoutProvider.ApplyOutcome.NO_CHANGE
                    ? TextureAtlasLayoutApplyResult.noChange()
                    : TextureAtlasLayoutApplyResult.applied();
        } catch (RuntimeException exception) {
            afterPublished = true;
            lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, false, Optional.empty());
            return failed(
                    TextureAtlasLayoutFailureCode.PROVIDER_FAILED, "Native texture atlas invocation failed safely.");
        } finally {
            if (!afterPublished) {
                lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, false, Optional.empty());
            }
        }
    }

    private Optional<String> validate(
            final TextureAtlasAuthoringState state, final TextureAtlasLayoutPlan plan, final boolean completeAtlas) {
        final TextureAtlasLayoutConstraints constraints = state.constraints();
        if (!plan.polygonPages().isEmpty()) {
            if (!completeAtlas) return Optional.of("Polygon pages require a complete-atlas target.");
            return validatePolygonPages(state, plan);
        }
        if (completeAtlas && !constraints.allowScaling() && plan.scale() != 1D) {
            return Optional.of("Complete-atlas authoring does not support scaled plans.");
        }
        if (!completeAtlas) {
            final double requested = constraints.singlePageOptions() == null
                    ? 1D
                    : constraints.singlePageOptions().requestedScale();
            if ((requested == 0D && plan.scale() > 1D)
                    || (requested > 0D && Math.abs(plan.scale() - requested) > 1e-12 * requested)) {
                return Optional.of("The plan does not respect the requested native scale.");
            }
        }
        if ((!completeAtlas && !plan.pageSizes().isEmpty())
                || (plan.pageSizes().isEmpty()
                        && (plan.pageWidth() != constraints.pageWidth()
                                || plan.pageHeight() != constraints.pageHeight()))
                || plan.pageCount() > constraints.maxPages()) {
            return Optional.of("The plan does not match the issued atlas page constraints.");
        }
        final Set<Integer> representedPages = new HashSet<>();
        for (TextureAtlasPlacement placement : plan.placements()) {
            representedPages.add(placement.pageIndex());
        }
        final Set<Integer> expectedPages = plan.placements().isEmpty()
                ? Set.of(0)
                : IntStream.range(0, plan.pageCount()).boxed().collect(java.util.stream.Collectors.toUnmodifiableSet());
        if ((plan.placements().isEmpty() && plan.pageCount() != 1)
                || (!plan.placements().isEmpty() && !representedPages.equals(expectedPages))) {
            return Optional.of("The plan must represent every declared atlas page exactly.");
        }
        final Map<String, TextureAtlasLayoutItem> items = new HashMap<>();
        for (TextureAtlasLayoutItem item : state.items()) items.put(item.textureId(), item);
        final Set<String> placements = new HashSet<>();
        for (TextureAtlasPlacement placement : plan.placements()) {
            placements.add(placement.textureId());
            final TextureAtlasLayoutItem item = items.get(placement.textureId());
            if (item == null) return Optional.of("The plan contains an unknown texture ID.");
            final boolean rotationAllowed = constraints.allowRotation();
            if (placement.rotated() && !rotationAllowed) {
                return Optional.of("The plan's rotation or scaled dimensions do not match the issued input.");
            }
            final boolean perPlacementScaling = completeAtlas && constraints.allowScaling() && plan.scale() == 1D;
            if (!perPlacementScaling) {
                final double width = Math.ceil((placement.rotated() ? item.height() : item.width()) * plan.scale());
                final double height = Math.ceil((placement.rotated() ? item.width() : item.height()) * plan.scale());
                if (placement.width() != width || placement.height() != height) {
                    return Optional.of("The plan's rotation or scaled dimensions do not match the issued input.");
                }
            }
            if (placement.x() < constraints.edgeMargin()
                    || placement.y() < constraints.edgeMargin()
                    || (long) placement.x() + placement.width() + constraints.edgeMargin()
                            > plan.pageSize(placement.pageIndex()).width()
                    || (long) placement.y() + placement.height() + constraints.edgeMargin()
                            > plan.pageSize(placement.pageIndex()).height()) {
                return Optional.of("The plan violates the atlas edge margin.");
            }
        }
        if (completeAtlas && !placements.equals(items.keySet())) {
            return Optional.of("The plan must place every issued texture exactly once.");
        }
        for (int leftIndex = 0; leftIndex < plan.placements().size(); leftIndex++) {
            final TextureAtlasPlacement left = plan.placements().get(leftIndex);
            for (int rightIndex = leftIndex + 1; rightIndex < plan.placements().size(); rightIndex++) {
                final TextureAtlasPlacement right = plan.placements().get(rightIndex);
                if (tooClose(left, right, constraints.itemPadding())) {
                    return Optional.of("The plan violates the required item padding.");
                }
            }
        }
        return Optional.empty();
    }

    private Optional<String> validatePolygonPages(TextureAtlasAuthoringState state, TextureAtlasLayoutPlan plan) {
        if (plan.pageCount() > state.constraints().maxPages()) return Optional.of("Atlas page budget exceeded.");
        if (plan.pageSizes().isEmpty()
                && (plan.pageWidth() != state.constraints().pageWidth()
                        || plan.pageHeight() != state.constraints().pageHeight()))
            return Optional.of("Polygon page size does not match issued constraints.");
        final Map<String, TextureAtlasLayoutItem> items = new HashMap<>();
        state.items().forEach(item -> items.put(item.textureId(), item));
        final Set<String> placed = new HashSet<>();
        for (var page : plan.polygonPages()) {
            var inputs = new java.util.ArrayList<dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem>();
            if (page.placements().isEmpty()) return Optional.of("Empty polygon output page.");
            for (var placement : page.placements()) {
                if (!Double.isFinite(placement.scale()) || placement.scale() <= 0D) {
                    return Optional.of("Polygon placement scale must be finite and positive.");
                }
                if (!state.constraints().allowScaling() && Math.abs(placement.scale() - 1D) > 1e-6) {
                    return Optional.of("Complete atlas requires source scale.");
                }
                var item = items.get(placement.textureId());
                if (item == null || !placed.add(placement.textureId()))
                    return Optional.of("Unknown or duplicate polygon image.");
                inputs.add(new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonItem(
                        item.textureId(),
                        item.width(),
                        item.height(),
                        item.outline() == null
                                ? dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline.rect(
                                        item.width(), item.height())
                                : item.outline(),
                        dev.turboism.sdk.cubism.textureatlas.TextureAtlasItemLayoutPolicy.participating(
                                item.textureId()),
                        item.outline() == null
                                ? dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutlineSource.BOUNDS_FALLBACK
                                : dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutlineSource.DRAW_DATA_SHAPES,
                        null,
                        false));
            }
            var constraints = new dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonConstraints(
                    page.pageWidth(),
                    page.pageHeight(),
                    state.constraints().edgeMargin(),
                    state.constraints().allowRotation()
                            ? dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode.FREE
                            : dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode.NONE,
                    1D,
                    page.backend(),
                    dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality.BALANCED);
            var violations = TextureAtlasPolygonPlanValidator.validate(
                    inputs, constraints, page, state.constraints().itemPadding());
            if (!violations.isEmpty()) return Optional.of(violations.get(0).message());
        }
        return placed.equals(items.keySet())
                ? Optional.empty()
                : Optional.of("The plan must place every issued texture exactly once.");
    }

    private boolean tooClose(final TextureAtlasPlacement left, final TextureAtlasPlacement right, final int padding) {
        if (left.pageIndex() != right.pageIndex()) return false;
        return (long) left.x() < (long) right.x() + right.width() + padding
                && (long) left.x() + left.width() + padding > right.x()
                && (long) left.y() < (long) right.y() + right.height() + padding
                && (long) left.y() + left.height() + padding > right.y();
    }

    private static TextureAtlasLayoutApplyResult failed(
            final TextureAtlasLayoutFailureCode code, final String message) {
        return TextureAtlasLayoutApplyResult.failed(code, message);
    }

    private record NativeTarget(Object ownerToken, TextureAtlasNativeInvocationCoordinator.Invocation invocation)
            implements TextureAtlasLayoutTarget {
        private NativeTarget {
            ownerToken = Objects.requireNonNull(ownerToken, "ownerToken");
            invocation = Objects.requireNonNull(invocation, "invocation");
        }

        boolean ownedBy(final Object candidate) {
            return ownerToken == candidate;
        }
    }

    private record RuntimeTarget(Object ownerToken, long generation, TextureAtlasAuthoringState state)
            implements TextureAtlasLayoutTarget {
        private RuntimeTarget {
            ownerToken = Objects.requireNonNull(ownerToken, "ownerToken");
            state = Objects.requireNonNull(state, "state");
        }

        boolean ownedBy(final Object candidate) {
            return ownerToken == candidate;
        }
    }
}
