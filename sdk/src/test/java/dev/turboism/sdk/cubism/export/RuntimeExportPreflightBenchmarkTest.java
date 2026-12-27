package dev.turboism.sdk.cubism.export;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.sun.management.ThreadMXBean;
import dev.turboism.sdk.cubism.core.CoreRuntimeInfo;
import dev.turboism.sdk.cubism.expressionpose.NativeExpressionPoseService;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.Aliases;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationAttributeKind;
import dev.turboism.sdk.cubism.model.AnimationBezierHandle;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.AnimationKeyframe;
import dev.turboism.sdk.cubism.model.AnimationScene;
import dev.turboism.sdk.cubism.model.AnimationTrack;
import dev.turboism.sdk.cubism.model.AnimationTrackKind;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.EffectParameterGroups;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterGroup;
import dev.turboism.sdk.cubism.model.ParameterGroups;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.owhitarea.OwHitAreaService;
import dev.turboism.sdk.cubism.physics.PhysicsSimulatorService;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Reproducible microbenchmark covering 64 animation scenes with dense Bezier/Linear keyframe
 * curves for {@link RuntimeExportPreflightEngine#evaluate} and
 * {@link RuntimeAnimationExporter#export}.
 */
class RuntimeExportPreflightBenchmarkTest {

    private static final int SCENE_COUNT = 64;
    private static final int CURVES_PER_SCENE = 8;
    private static final int KEYFRAMES_PER_CURVE = 60;
    private static final int WARMUP_RUNS = 2;
    private static final int MEASURED_RUNS = 5;

    @Test
    void benchmarkSixtyFourScenesPreflightAndExport() {
        final BenchmarkFixture fixture = BenchmarkFixture.create(SCENE_COUNT, CURVES_PER_SCENE, KEYFRAMES_PER_CURVE);
        final RuntimeAnimationExportSettings exportSettings = new RuntimeAnimationExportSettings(
                "BenchMotion",
                Set.of(RuntimeAnimationAssetKind.values()),
                0.25,
                0.5,
                List.of(),
                List.of(List.of(
                        new RuntimeAnimationExportSettings.PosePart("PartArmL", List.of()),
                        new RuntimeAnimationExportSettings.PosePart("PartArmR", List.of()))),
                List.of(),
                true,
                Map.of("Param0", 0.2),
                Map.of("Param0", 0.3),
                List.of());
        final RuntimeExportPreflightOptions preflightOptions = new RuntimeExportPreflightOptions(
                Optional.empty(),
                Set.of(),
                RuntimeExportPreflightOptions.DEFAULT_MAX_FINDINGS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TOTAL_TEXTURE_PIXELS,
                RuntimeExportPreflightOptions.DEFAULT_MAX_TEXTURE_DIMENSION,
                false,
                Optional.empty(),
                Optional.of(exportSettings),
                Optional.empty(),
                true,
                true,
                true,
                true,
                true,
                true);

        final ThreadMXBean threadBean = ManagementFactory.getThreadMXBean() instanceof ThreadMXBean bean
                        && bean.isThreadAllocatedMemorySupported()
                ? bean
                : null;
        final long threadId = Thread.currentThread().getId();

        // Warmup
        for (int i = 0; i < WARMUP_RUNS; i++) {
            final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                    fixture.model,
                    fixture.scenes,
                    CoreRuntimeInfo.unavailable(),
                    PhysicsSimulatorService.unavailable(),
                    NativeExpressionPoseService.unavailable(),
                    OwHitAreaService.unavailable(),
                    "5.3.05",
                    "bench-snap",
                    preflightOptions,
                    () -> false);
            assertEquals(RuntimeExportPreflightDecision.READY, report.decision());
            final List<RuntimeAnimationAsset> assets =
                    RuntimeAnimationExporter.export(fixture.scenes.get(0), fixture.model, exportSettings);
            assertEquals(5, assets.size());
        }

        // Measure RuntimeExportPreflightEngine.evaluate across 64 scenes
        long totalPreflightNanos = 0L;
        long totalPreflightBytes = 0L;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            final long allocBefore = threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) : 0L;
            final long start = System.nanoTime();
            final RuntimeExportPreflightReport report = RuntimeExportPreflightEngine.evaluate(
                    fixture.model,
                    fixture.scenes,
                    CoreRuntimeInfo.unavailable(),
                    PhysicsSimulatorService.unavailable(),
                    NativeExpressionPoseService.unavailable(),
                    OwHitAreaService.unavailable(),
                    "5.3.05",
                    "bench-snap",
                    preflightOptions,
                    () -> false);
            totalPreflightNanos += System.nanoTime() - start;
            totalPreflightBytes += threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) - allocBefore : 0L;
            assertEquals(RuntimeExportPreflightDecision.READY, report.decision());
        }

        // Measure RuntimeAnimationExporter.export across all 64 scenes
        long totalExportNanos = 0L;
        long totalExportBytes = 0L;
        for (int i = 0; i < MEASURED_RUNS; i++) {
            final long allocBefore = threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) : 0L;
            final long start = System.nanoTime();
            for (final AnimationScene scene : fixture.scenes) {
                final List<RuntimeAnimationAsset> assets =
                        RuntimeAnimationExporter.export(scene, fixture.model, exportSettings);
                assertEquals(5, assets.size());
            }
            totalExportNanos += System.nanoTime() - start;
            totalExportBytes += threadBean != null ? threadBean.getThreadAllocatedBytes(threadId) - allocBefore : 0L;
        }

        final double avgPreflightMs = (totalPreflightNanos / (double) MEASURED_RUNS) / 1_000_000.0;
        final double avgPreflightMb = (totalPreflightBytes / (double) MEASURED_RUNS) / (1024.0 * 1024.0);
        final double avgExportMs = (totalExportNanos / (double) MEASURED_RUNS) / 1_000_000.0;
        final double avgExportMb = (totalExportBytes / (double) MEASURED_RUNS) / (1024.0 * 1024.0);

        System.out.printf(
                Locale.ROOT,
                "[BENCHMARK 64x%dx%d] preflight: %.2f ms, %.2f MiB/run | export(64 scenes): %.2f ms, %.2f MiB/run%n",
                CURVES_PER_SCENE,
                KEYFRAMES_PER_CURVE,
                avgPreflightMs,
                avgPreflightMb,
                avgExportMs,
                avgExportMb);

        assertTrue(avgPreflightMs >= 0.0);
        assertTrue(avgExportMs >= 0.0);
    }

    private static final class BenchmarkFixture {
        final CubismModel model;
        final List<AnimationScene> scenes;

        private BenchmarkFixture(final CubismModel model, final List<AnimationScene> scenes) {
            this.model = model;
            this.scenes = scenes;
        }

        static BenchmarkFixture create(final int sceneCount, final int curvesPerScene, final int keyframesPerCurve) {
            final List<Parameter> parameters = new ArrayList<>(curvesPerScene);
            final List<String> paramIds = new ArrayList<>(curvesPerScene);
            for (int p = 0; p < curvesPerScene; p++) {
                final String id = "Param" + p;
                paramIds.add(id);
                parameters.add(fakeParameter(id));
            }
            final List<Part> parts = List.of(fakePart("PartArmL"), fakePart("PartArmR"));
            final List<Drawable> drawables = List.of(fakeDrawable("ArtMesh0", paramIds, "tag=bench"));
            final List<AtlasTexture> atlases = List.of(fakeAtlas());
            final List<ParameterGroup> paramGroups = List.of(fakeParamGroup(paramIds));

            final CubismModel model = buildModel(parameters, parts, drawables, atlases, paramGroups);

            final List<AnimationScene> scenes = new ArrayList<>(sceneCount);
            for (int s = 0; s < sceneCount; s++) {
                final List<AnimationAttribute> attrs = new ArrayList<>(curvesPerScene);
                for (int c = 0; c < curvesPerScene; c++) {
                    final List<AnimationKeyframe> keys = new ArrayList<>(keyframesPerCurve);
                    for (int k = 0; k < keyframesPerCurve; k++) {
                        final int frame = k * 2;
                        final double value = Math.sin((s + c + k) * 0.1) * 10.0;
                        final AnimationCurveType type =
                                (k % 2 == 0) ? AnimationCurveType.BEZIER : AnimationCurveType.LINEAR;
                        final AnimationBezierHandle in =
                                k > 0 ? new AnimationBezierHandle(frame - 0.5f, value - 0.25, false) : null;
                        final AnimationBezierHandle out = k < keyframesPerCurve - 1
                                ? new AnimationBezierHandle(frame + 0.5f, value + 0.25, false)
                                : null;
                        keys.add(keyframe(frame, value, type, in, out));
                    }
                    attrs.add(fakeAttribute("Param" + c, keys));
                }
                final AnimationTrack childTrack = fakeTrack("child-" + s, attrs, List.of(), Map.of(10, "Step" + s));
                final AnimationTrack rootTrack = fakeTrack("root-" + s, List.of(), List.of(childTrack), Map.of());
                scenes.add(fakeScene("scene-" + s, "Scene" + s, List.of(rootTrack)));
            }
            return new BenchmarkFixture(model, List.copyOf(scenes));
        }

        private static CubismModel buildModel(
                final List<Parameter> parameters,
                final List<Part> parts,
                final List<Drawable> drawables,
                final List<AtlasTexture> atlases,
                final List<ParameterGroup> paramGroups) {
            final Parameters paramsProxy = proxy(Parameters.class, (m, a) -> switch (m.getName()) {
                case "all" -> parameters;
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Drawables drawablesProxy = proxy(Drawables.class, (m, a) -> switch (m.getName()) {
                case "all" -> drawables;
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Deformers deformersProxy = proxy(Deformers.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.of();
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Parts partsProxy = proxy(Parts.class, (m, a) -> switch (m.getName()) {
                case "all" -> parts;
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Glues gluesProxy = proxy(Glues.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.of();
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final Aliases aliasesProxy = proxy(Aliases.class, (m, a) -> switch (m.getName()) {
                case "all" -> List.of();
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final ParameterGroups groupsProxy = proxy(ParameterGroups.class, (m, a) -> switch (m.getName()) {
                case "all" -> paramGroups;
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final ModelTextures texturesProxy = proxy(ModelTextures.class, (m, a) -> switch (m.getName()) {
                case "atlases", "textureAtlases" -> atlases;
                case "modelImages" -> List.of();
                default -> throw new UnsupportedOperationException(m.getName());
            });
            final EffectParameterGroups effectGroups = new EffectParameterGroups() {
                @Override
                public List<ParameterId> eyeBlinkParameterIds() {
                    return List.of(new ParameterId("Param0"));
                }

                @Override
                public List<ParameterId> lipSyncParameterIds() {
                    return List.of();
                }
            };
            return proxy(CubismModel.class, (m, a) -> switch (m.getName()) {
                case "id" -> new ModelId("bench-model");
                case "name" -> "BenchModel";
                case "parameters" -> paramsProxy;
                case "drawables" -> drawablesProxy;
                case "deformers" -> deformersProxy;
                case "parts" -> partsProxy;
                case "glues" -> gluesProxy;
                case "aliases" -> aliasesProxy;
                case "parameterGroups" -> groupsProxy;
                case "textures" -> texturesProxy;
                case "effectParameterGroups" -> effectGroups;
                case "physicsSettings" -> null;
                case "targetVersion" -> Optional.of(ModelTargetVersion.CUBISM_5_3);
                case "animationDocuments" -> List.of();
                case "openReadScope" -> (CubismModel.ReadScope) () -> {};
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static Parameter fakeParameter(final String id) {
            return proxy(Parameter.class, (m, a) -> switch (m.getName()) {
                case "id" -> new ParameterId(id);
                case "name" -> Optional.of(id);
                case "getMinimumValue" -> -30.0f;
                case "getMaximumValue" -> 30.0f;
                case "getDefaultValue" -> 0.0f;
                case "getValue" -> 0.0f;
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static Part fakePart(final String id) {
            return proxy(Part.class, (m, a) -> switch (m.getName()) {
                case "id" -> new PartId(id);
                case "name" -> id;
                case "maskIds" -> List.of();
                case "parentId" -> Optional.<PartId>empty();
                case "childIds" -> List.of();
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static Drawable fakeDrawable(final String id, final List<String> paramIds, final String userData) {
            final List<ParameterId> bound =
                    paramIds.stream().map(ParameterId::new).toList();
            return proxy(Drawable.class, (m, a) -> switch (m.getName()) {
                case "id" -> new ArtMeshId(id);
                case "name" -> id;
                case "maskIds" -> List.of();
                case "parameterIds" -> bound;
                case "userData" -> userData;
                case "parentDeformerId" -> Optional.<DeformerId>empty();
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static AtlasTexture fakeAtlas() {
            return proxy(AtlasTexture.class, (m, a) -> switch (m.getName()) {
                case "id" -> new TextureAtlasId("Atlas_0");
                case "index" -> 0;
                case "name" -> "Atlas0";
                case "width" -> 2048;
                case "height" -> 2048;
                case "modelImageCount" -> 1;
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static ParameterGroup fakeParamGroup(final List<String> paramIds) {
            final List<ParameterId> ids =
                    paramIds.stream().map(ParameterId::new).toList();
            return proxy(ParameterGroup.class, (m, a) -> switch (m.getName()) {
                case "id" -> new ParameterGroupId("Group0");
                case "name" -> Optional.of("Group0");
                case "parameterIds" -> ids;
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static AnimationScene fakeScene(
                final String guid, final String name, final List<AnimationTrack> tracks) {
            return proxy(AnimationScene.class, (m, a) -> switch (m.getName()) {
                case "guid" -> guid;
                case "name" -> name;
                case "framesPerSecond" -> 30.0;
                case "durationFrames" -> 120;
                case "startFrame" -> 0;
                case "playheadFrame" -> 30;
                case "loopMotion" -> true;
                case "defaultCurveType" -> AnimationCurveType.LINEAR;
                case "tracks" -> tracks;
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static AnimationTrack fakeTrack(
                final String guid,
                final List<AnimationAttribute> attrs,
                final List<AnimationTrack> children,
                final Map<Integer, String> userDataEvents) {
            return proxy(AnimationTrack.class, (m, a) -> switch (m.getName()) {
                case "guid" -> guid;
                case "name" -> guid;
                case "kind" -> AnimationTrackKind.LIVE2D_MODEL;
                case "attributes" -> attrs;
                case "children" -> children;
                case "userDataEvents" -> userDataEvents;
                case "startFrame" -> 0;
                case "durationFrames" -> 120;
                case "visible", "editable" -> true;
                case "muted" -> false;
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        private static AnimationKeyframe keyframe(
                final int frame,
                final double value,
                final AnimationCurveType curveType,
                final AnimationBezierHandle inHandle,
                final AnimationBezierHandle outHandle) {
            return new AnimationKeyframe() {
                @Override
                public int frame() {
                    return frame;
                }

                @Override
                public OptionalDouble value() {
                    return OptionalDouble.of(value);
                }

                @Override
                public Optional<Point2> pointValue() {
                    return Optional.empty();
                }

                @Override
                public Optional<AnimationCurveType> curveType() {
                    return Optional.of(curveType);
                }

                @Override
                public Optional<AnimationBezierHandle> inHandle() {
                    return Optional.ofNullable(inHandle);
                }

                @Override
                public Optional<AnimationBezierHandle> outHandle() {
                    return Optional.ofNullable(outHandle);
                }
            };
        }

        private static AnimationAttribute fakeAttribute(final String id, final List<AnimationKeyframe> keyframes) {
            final Optional<ParameterId> pid = Optional.of(new ParameterId(id));
            return proxy(AnimationAttribute.class, (m, a) -> switch (m.getName()) {
                case "id" -> id;
                case "name" -> id;
                case "guid" -> "attr-" + id;
                case "effectId" -> "Param";
                case "parameterId" -> pid;
                case "partId" -> Optional.<PartId>empty();
                case "kind" -> AnimationAttributeKind.FLOAT;
                case "active", "editable" -> true;
                case "keyframes" -> keyframes;
                case "fadeInMillis", "fadeOutMillis" -> OptionalInt.empty();
                default -> throw new UnsupportedOperationException(m.getName());
            });
        }

        @SuppressWarnings("unchecked")
        private static <T> T proxy(
                final Class<T> iface,
                final java.util.function.BiFunction<java.lang.reflect.Method, Object[], Object> handler) {
            return (T) Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (p, m, a) -> {
                if (m.getDeclaringClass() == Object.class) {
                    return switch (m.getName()) {
                        case "toString" -> iface.getSimpleName() + "Proxy";
                        case "hashCode" -> System.identityHashCode(p);
                        case "equals" -> p == a[0];
                        default -> null;
                    };
                }
                return handler.apply(m, a);
            });
        }
    }
}
